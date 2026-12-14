// SPDX-License-Identifier: GPL-3.0-or-later

#include <jni.h>

#include <android/log.h>
#include <GLES3/gl3.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <exception>
#include <string>
#include <unordered_set>

extern "C" {
typedef void* projectm_handle;
typedef void* projectm_playlist_handle;

projectm_handle projectm_create();
void projectm_destroy(projectm_handle instance);
void projectm_set_window_size(projectm_handle instance, size_t width, size_t height);
void projectm_opengl_render_frame(projectm_handle instance);
void projectm_pcm_add_float(projectm_handle instance, const float* samples, unsigned int count, int channels);
void projectm_set_preset_duration(projectm_handle instance, double seconds);
void projectm_set_soft_cut_duration(projectm_handle instance, double seconds);
void projectm_set_preset_locked(projectm_handle instance, bool lock);
void projectm_set_texture_search_paths(projectm_handle instance, const char** texture_search_paths, size_t count);
char* projectm_take_shader_failure();

typedef enum {
    SORT_PREDICATE_FULL_PATH,
    SORT_PREDICATE_FILENAME_ONLY
} projectm_playlist_sort_predicate;
typedef enum {
    SORT_ORDER_ASCENDING,
    SORT_ORDER_DESCENDING
} projectm_playlist_sort_order;

projectm_playlist_handle projectm_playlist_create(projectm_handle projectm_instance);
void projectm_playlist_destroy(projectm_playlist_handle instance);
void projectm_playlist_set_retry_count(projectm_playlist_handle instance, uint32_t retry_count);
void projectm_playlist_set_preset_switch_failed_event_callback(
    projectm_playlist_handle instance,
    void (*callback)(const char*, const char*, void*),
    void* user_data);
uint32_t projectm_playlist_add_path(projectm_playlist_handle instance, const char* path, bool recurse, bool allow_duplicates);
void projectm_playlist_sort(projectm_playlist_handle instance, uint32_t start_index, uint32_t count,
                            projectm_playlist_sort_predicate predicate, projectm_playlist_sort_order order);
uint32_t projectm_playlist_set_position(projectm_playlist_handle instance, uint32_t new_position, bool hard_cut);
uint32_t projectm_playlist_play_next(projectm_playlist_handle instance, bool hard_cut);
uint32_t projectm_playlist_play_previous(projectm_playlist_handle instance, bool hard_cut);
uint32_t projectm_playlist_get_position(projectm_playlist_handle instance);
uint32_t projectm_playlist_size(projectm_playlist_handle instance);
char* projectm_playlist_item(projectm_playlist_handle instance, uint32_t index);
void projectm_playlist_free_string(char* string);
void projectm_playlist_clear(projectm_playlist_handle instance);
bool projectm_playlist_remove_preset(projectm_playlist_handle instance, uint32_t index);
bool projectm_playlist_insert_preset(projectm_playlist_handle instance, const char* filename, uint32_t index, bool allow_duplicates);
}

namespace {
constexpr int kStereo = 2;
constexpr const char* kLogTag = "PhosphorVis";

struct State {
    projectm_handle pm = nullptr;
    projectm_playlist_handle playlist = nullptr;
    std::unordered_set<std::string> blacklist;
    std::string pendingFailure;
    bool skipping = false;
    double pcmRms = 0;
    int rendersWithoutPcm = 0;
    std::string watchPath;
    std::chrono::steady_clock::time_point presetSince{};
    std::chrono::steady_clock::time_point lastSample{};
    std::chrono::steady_clock::time_point blackSince{};
    bool blackTiming = false;
    GLuint watchTex = 0;
    GLuint watchFbo = 0;
};

State* state(jlong handle) { return reinterpret_cast<State*>(handle); }

std::string itemAt(projectm_playlist_handle playlist, uint32_t index)
{
    char* item = projectm_playlist_item(playlist, index);
    if (item == nullptr)
    {
        return {};
    }
    std::string path(item);
    projectm_playlist_free_string(item);
    return path;
}

std::string baseName(const std::string& path)
{
    const auto slash = path.find_last_of('/');
    std::string name = slash == std::string::npos ? path : path.substr(slash + 1);
    const auto dot = name.rfind(".milk");
    if (dot != std::string::npos)
    {
        name.erase(dot);
    }
    return name;
}

std::string labelFor(State* current)
{
    if (current == nullptr || current->playlist == nullptr)
    {
        return "Presets";
    }
    const uint32_t count = projectm_playlist_size(current->playlist);
    if (count == 0)
    {
        return "Presets";
    }
    const uint32_t index = projectm_playlist_get_position(current->playlist);
    char indexText[16];
    std::snprintf(indexText, sizeof(indexText), "%02u", index);
    std::string pretty = baseName(itemAt(current->playlist, index));
    if (pretty.size() > 3 &&
        pretty[0] >= '0' && pretty[0] <= '9' &&
        pretty[1] >= '0' && pretty[1] <= '9' &&
        pretty[2] == '-')
    {
        pretty.erase(0, 3);
    }
    return std::string(indexText) + "  " + pretty;
}

void skipBlacklisted(State* current);

void logFailure(const std::string& path, const std::string& message)
{
    __android_log_print(ANDROID_LOG_ERROR, kLogTag, "preset failed: %s: %s",
                        baseName(path).c_str(), message.c_str());
}

void resetWatch(State* current)
{
    if (current == nullptr)
    {
        return;
    }
    current->watchPath.clear();
    current->blackTiming = false;
}

void observePcm(State* current, const float* samples, unsigned int count)
{
    if (current == nullptr || samples == nullptr || count == 0)
    {
        return;
    }
    double sum = 0;
    for (unsigned int i = 0; i < count; ++i)
    {
        const double sample = samples[i];
        sum += sample * sample;
    }
    const double rms = std::sqrt(sum / static_cast<double>(count));
    current->pcmRms = current->pcmRms * 0.5 + rms * 0.5;
    current->rendersWithoutPcm = 0;
}

bool ensureWatchTarget(State* current)
{
    if (current->watchFbo != 0)
    {
        return true;
    }
    glGenTextures(1, &current->watchTex);
    glBindTexture(GL_TEXTURE_2D, current->watchTex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 16, 16, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glGenFramebuffers(1, &current->watchFbo);
    glBindFramebuffer(GL_FRAMEBUFFER, current->watchFbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, current->watchTex, 0);
    const bool ok = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);
    if (!ok)
    {
        glDeleteFramebuffers(1, &current->watchFbo);
        glDeleteTextures(1, &current->watchTex);
        current->watchFbo = 0;
        current->watchTex = 0;
    }
    return ok;
}

// Presets 13, 15 and 18 in 1.0.8 compiled and drew without a shader or load error, so the
// failure callback never ran. Sample a 16x16 downsample of the frame. After the preset has
// been up for 2s, if that image stays near black for 3s while audio is actually playing,
// blacklist it and hard-cut forward. Silence does not count, so a dark preset during a
// quiet passage stays put.
void watchBlackFrame(State* current)
{
    if (current == nullptr || current->playlist == nullptr || current->skipping)
    {
        return;
    }
    const auto now = std::chrono::steady_clock::now();
    const uint32_t index = projectm_playlist_get_position(current->playlist);
    const std::string path = itemAt(current->playlist, index);
    if (path != current->watchPath)
    {
        current->watchPath = path;
        current->presetSince = now;
        current->lastSample = now;
        current->blackTiming = false;
        return;
    }
    if (now - current->presetSince < std::chrono::seconds(2))
    {
        return;
    }
    if (now - current->lastSample < std::chrono::milliseconds(500))
    {
        return;
    }
    current->lastSample = now;

    if (current->rendersWithoutPcm > 20)
    {
        current->pcmRms = 0;
    }
    constexpr double kAudibleRms = 0.02;
    if (current->pcmRms < kAudibleRms)
    {
        current->blackTiming = false;
        return;
    }

    GLint viewport[4] = {0, 0, 0, 0};
    glGetIntegerv(GL_VIEWPORT, viewport);
    const int width = viewport[2];
    const int height = viewport[3];
    if (width < 16 || height < 16 || !ensureWatchTarget(current))
    {
        return;
    }
    while (glGetError() != GL_NO_ERROR)
    {
    }
    glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, current->watchFbo);
    glBlitFramebuffer(0, 0, width, height, 0, 0, 16, 16, GL_COLOR_BUFFER_BIT, GL_LINEAR);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, current->watchFbo);
    unsigned char pixels[16 * 16 * 4];
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    glReadPixels(0, 0, 16, 16, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    const GLenum error = glGetError();
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    if (error != GL_NO_ERROR)
    {
        return;
    }

    double luma = 0;
    for (int i = 0; i < 16 * 16; ++i)
    {
        luma += 0.2126 * pixels[i * 4] + 0.7152 * pixels[i * 4 + 1] + 0.0722 * pixels[i * 4 + 2];
    }
    luma /= 256.0;
    constexpr double kNearBlack = 3.0;
    if (luma >= kNearBlack)
    {
        current->blackTiming = false;
        return;
    }
    if (!current->blackTiming)
    {
        current->blackTiming = true;
        current->blackSince = now;
        return;
    }
    if (now - current->blackSince < std::chrono::seconds(3))
    {
        return;
    }

    char detail[128];
    std::snprintf(detail, sizeof(detail),
                  "black frame while audio is playing (luma %.2f, rms %.3f)",
                  luma, current->pcmRms);
    logFailure(path, detail);
    current->blacklist.insert(path);
    const bool wrap = index + 1 >= projectm_playlist_size(current->playlist);
    projectm_playlist_play_next(current->playlist, true);
    if (wrap)
    {
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "wrap after black frame, hard cut to 0");
    }
    resetWatch(current);
    skipBlacklisted(current);
}

// Hard-cut forward until the current file is not blacklisted. Wrapping uses a hard cut
// so a blend cannot carry a black framebuffer into preset 0.
void skipBlacklisted(State* current)
{
    if (current == nullptr || current->playlist == nullptr || current->skipping)
    {
        return;
    }
    current->skipping = true;
    const uint32_t count = projectm_playlist_size(current->playlist);
    for (uint32_t attempt = 0; attempt < count; ++attempt)
    {
        const uint32_t index = projectm_playlist_get_position(current->playlist);
        const std::string path = itemAt(current->playlist, index);
        if (current->blacklist.find(path) == current->blacklist.end())
        {
            break;
        }
        const bool wrap = index + 1 >= count;
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "skipping blacklisted %u %s hard=%d",
                            index, baseName(path).c_str(), wrap ? 1 : 0);
        projectm_playlist_play_next(current->playlist, true);
    }
    current->skipping = false;
}

void onPresetFailed(const char* filename, const char* message, void* userData)
{
    auto* current = reinterpret_cast<State*>(userData);
    if (current == nullptr)
    {
        return;
    }
    const std::string path = filename == nullptr ? std::string() : std::string(filename);
    const std::string text = message == nullptr ? std::string("preset failed") : std::string(message);
    logFailure(path, text);
    if (!path.empty())
    {
        current->blacklist.insert(path);
    }
    current->pendingFailure = path;
}

bool noteShaderFailure(State* current)
{
    char* error = projectm_take_shader_failure();
    if (error == nullptr)
    {
        return false;
    }
    const std::string message(error);
    delete[] error;
    if (current == nullptr || current->playlist == nullptr)
    {
        return false;
    }
    const uint32_t index = projectm_playlist_get_position(current->playlist);
    const std::string path = itemAt(current->playlist, index);
    logFailure(path, message);
    current->blacklist.insert(path);
    const bool wrap = index + 1 >= projectm_playlist_size(current->playlist);
    projectm_playlist_play_next(current->playlist, true);
    if (wrap)
    {
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "wrap after shader failure, hard cut to 0");
    }
    resetWatch(current);
    skipBlacklisted(current);
    return true;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeCreate(JNIEnv*, jclass) {
    auto* created = new State();
    created->pm = projectm_create();
    if (created->pm == nullptr)
    {
        delete created;
        return 0;
    }
    created->playlist = projectm_playlist_create(created->pm);
    projectm_set_preset_duration(created->pm, 20.0);
    projectm_set_soft_cut_duration(created->pm, 2.5);
    // Retry count 0 makes the playlist call the failure callback immediately. A higher
    // count swallows the error inside projectM and never logs the preset that failed.
    projectm_playlist_set_retry_count(created->playlist, 0);
    projectm_playlist_set_preset_switch_failed_event_callback(created->playlist, onPresetFailed, created);
    return reinterpret_cast<jlong>(created);
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    auto* current = state(handle);
    if (current == nullptr)
    {
        return;
    }
    if (current->playlist != nullptr)
    {
        projectm_playlist_set_preset_switch_failed_event_callback(current->playlist, nullptr, nullptr);
        projectm_playlist_destroy(current->playlist);
    }
    if (current->pm != nullptr)
    {
        projectm_destroy(current->pm);
    }
    delete current;
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeResize(JNIEnv*, jclass, jlong handle, jint width, jint height) {
    auto* current = state(handle);
    if (current == nullptr || current->pm == nullptr || width <= 0 || height <= 0)
    {
        return;
    }
    projectm_set_window_size(current->pm, static_cast<size_t>(width), static_cast<size_t>(height));
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativePcm(JNIEnv* env, jclass, jlong handle, jfloatArray samples, jint frames) {
    auto* current = state(handle);
    if (current == nullptr || current->pm == nullptr || samples == nullptr || frames <= 0)
    {
        return;
    }
    const jint available = env->GetArrayLength(samples) / kStereo;
    const auto count = static_cast<unsigned int>(std::min(frames, available));
    if (count == 0)
    {
        return;
    }
    jfloat* data = env->GetFloatArrayElements(samples, nullptr);
    if (data == nullptr)
    {
        return;
    }
    projectm_pcm_add_float(current->pm, data, count, kStereo);
    observePcm(current, data, count * kStereo);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeRender(JNIEnv*, jclass, jlong handle) {
    auto* current = state(handle);
    if (current == nullptr || current->pm == nullptr)
    {
        return;
    }
    try
    {
        projectm_opengl_render_frame(current->pm);
    }
    catch (const std::exception& ex)
    {
        if (current->playlist == nullptr)
        {
            return;
        }
        const uint32_t index = projectm_playlist_get_position(current->playlist);
        const std::string path = itemAt(current->playlist, index);
        logFailure(path, ex.what());
        current->blacklist.insert(path);
        projectm_playlist_play_next(current->playlist, true);
        resetWatch(current);
        skipBlacklisted(current);
        return;
    }
    catch (...)
    {
        if (current->playlist == nullptr)
        {
            return;
        }
        const uint32_t index = projectm_playlist_get_position(current->playlist);
        const std::string path = itemAt(current->playlist, index);
        logFailure(path, "preset render failed");
        current->blacklist.insert(path);
        projectm_playlist_play_next(current->playlist, true);
        resetWatch(current);
        skipBlacklisted(current);
        return;
    }
    current->rendersWithoutPcm += 1;
    const bool shaderFailed = noteShaderFailure(current);
    const bool loadFailed = !current->pendingFailure.empty();
    if (loadFailed)
    {
        current->pendingFailure.clear();
        resetWatch(current);
        skipBlacklisted(current);
    }
    if (!shaderFailed && !loadFailed)
    {
        watchBlackFrame(current);
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeAddPath(JNIEnv* env, jclass, jlong handle, jstring path) {
    auto* current = state(handle);
    if (current == nullptr || current->playlist == nullptr || path == nullptr)
    {
        return 0;
    }
    const char* chars = env->GetStringUTFChars(path, nullptr);
    const uint32_t added = projectm_playlist_add_path(current->playlist, chars, true, false);
    env->ReleaseStringUTFChars(path, chars);
    return static_cast<jint>(added);
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeSetTexturePath(JNIEnv* env, jclass, jlong handle, jstring path) {
    auto* current = state(handle);
    if (current == nullptr || current->pm == nullptr || path == nullptr)
    {
        return;
    }
    const char* chars = env->GetStringUTFChars(path, nullptr);
    const char* paths[] = {chars};
    projectm_set_texture_search_paths(current->pm, paths, 1);
    env->ReleaseStringUTFChars(path, chars);
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeShowFirst(JNIEnv*, jclass, jlong handle) {
    auto* current = state(handle);
    if (current == nullptr || current->playlist == nullptr || projectm_playlist_size(current->playlist) == 0)
    {
        return;
    }
    // Directory order is not filename order. Sort, then pin the projectM idle
    // preset at 0 so wraparound from the last preset lands on the logo.
    const uint32_t count = projectm_playlist_size(current->playlist);
    projectm_playlist_sort(current->playlist, 0, count, SORT_PREDICATE_FILENAME_ONLY, SORT_ORDER_ASCENDING);
    const uint32_t sorted = projectm_playlist_size(current->playlist);
    for (uint32_t i = 0; i < sorted; ++i)
    {
        const std::string path = itemAt(current->playlist, i);
        if (baseName(path) != "00-projectM idle")
        {
            continue;
        }
        if (i != 0 && projectm_playlist_remove_preset(current->playlist, i))
        {
            projectm_playlist_insert_preset(current->playlist, path.c_str(), 0, true);
        }
        break;
    }
    projectm_playlist_set_position(current->playlist, 0, true);
    skipBlacklisted(current);
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeClear(JNIEnv*, jclass, jlong handle) {
    auto* current = state(handle);
    if (current == nullptr || current->playlist == nullptr)
    {
        return;
    }
    projectm_playlist_clear(current->playlist);
    current->blacklist.clear();
    resetWatch(current);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeSelect(JNIEnv* env, jclass, jlong handle, jstring name) {
    auto* current = state(handle);
    if (current == nullptr || current->playlist == nullptr || name == nullptr)
    {
        return JNI_FALSE;
    }
    const char* chars = env->GetStringUTFChars(name, nullptr);
    const std::string wanted = baseName(chars == nullptr ? std::string() : std::string(chars));
    if (chars != nullptr)
    {
        env->ReleaseStringUTFChars(name, chars);
    }
    const uint32_t count = projectm_playlist_size(current->playlist);
    for (uint32_t i = 0; i < count; ++i)
    {
        if (baseName(itemAt(current->playlist, i)) != wanted)
        {
            continue;
        }
        projectm_playlist_set_position(current->playlist, i, true);
        skipBlacklisted(current);
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeCurrentFile(JNIEnv* env, jclass, jlong handle) {
    auto* current = state(handle);
    if (current == nullptr || current->playlist == nullptr || projectm_playlist_size(current->playlist) == 0)
    {
        return env->NewStringUTF("");
    }
    const uint32_t index = projectm_playlist_get_position(current->playlist);
    return env->NewStringUTF(itemAt(current->playlist, index).c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeStep(JNIEnv*, jclass, jlong handle, jint direction, jboolean hardCut) {
    auto* current = state(handle);
    if (current == nullptr || current->playlist == nullptr)
    {
        return;
    }
    const uint32_t count = projectm_playlist_size(current->playlist);
    const uint32_t index = count == 0 ? 0 : projectm_playlist_get_position(current->playlist);
    const bool wrap = count > 0 && ((direction < 0 && index == 0) || (direction >= 0 && index + 1 >= count));
    const bool cut = hardCut == JNI_TRUE || wrap;
    if (direction < 0)
    {
        projectm_playlist_play_previous(current->playlist, cut);
    }
    else
    {
        projectm_playlist_play_next(current->playlist, cut);
    }
    if (wrap)
    {
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "wrap %u -> %u hard cut", index,
                            projectm_playlist_get_position(current->playlist));
    }
    skipBlacklisted(current);
}

extern "C" JNIEXPORT void JNICALL
Java_com_phosphor_player_vis_ProjectM_nativeLock(JNIEnv*, jclass, jlong handle, jboolean locked) {
    auto* current = state(handle);
    if (current == nullptr || current->pm == nullptr)
    {
        return;
    }
    projectm_set_preset_locked(current->pm, locked == JNI_TRUE);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_phosphor_player_vis_ProjectM_nativePresetName(JNIEnv* env, jclass, jlong handle) {
    return env->NewStringUTF(labelFor(state(handle)).c_str());
}
