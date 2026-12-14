// SPDX-License-Identifier: GPL-3.0-or-later
// Thin Emscripten entry for projectM 4.1.4. Preset text is passed in from the page.

#include <GLES3/gl3.h>
#include <SDL.h>
#include <emscripten.h>
#include <emscripten/html5.h>
#include <projectM-4/audio.h>
#include <projectM-4/core.h>
#include <projectM-4/parameters.h>
#include <projectM-4/render_opengl.h>

static projectm_handle pm = nullptr;
static SDL_Window* window = nullptr;
static SDL_GLContext gl = nullptr;

static void enable_float_textures() {
    EMSCRIPTEN_WEBGL_CONTEXT_HANDLE ctx = emscripten_webgl_get_current_context();
    if (!ctx) return;
    emscripten_webgl_enable_extension(ctx, "OES_texture_float");
    emscripten_webgl_enable_extension(ctx, "OES_texture_float_linear");
    emscripten_webgl_enable_extension(ctx, "EXT_color_buffer_float");
}

static void resize_surface(int w, int h) {
    // Updates the drawing buffer without assigning canvas.width from JS, which
    // would drop the WebGL context and every projectM texture with it.
    emscripten_set_canvas_element_size("#vis", w, h);
    if (window) SDL_SetWindowSize(window, w, h);
    if (gl) {
        SDL_GL_MakeCurrent(window, gl);
        glViewport(0, 0, w, h);
    }
    if (pm) projectm_set_window_size(pm, static_cast<size_t>(w), static_cast<size_t>(h));
}

extern "C" {

EMSCRIPTEN_KEEPALIVE
int pm_init(int w, int h) {
    if (w < 16) w = 16;
    if (h < 16) h = 16;
    emscripten_set_canvas_element_size("#vis", w, h);
    if (!window) {
        if (SDL_Init(SDL_INIT_VIDEO) != 0) return 0;
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 3);
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 0);
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES);
        SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, 1);
        SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, 0);
        window = SDL_CreateWindow(
            "Ampinator",
            SDL_WINDOWPOS_UNDEFINED,
            SDL_WINDOWPOS_UNDEFINED,
            w,
            h,
            SDL_WINDOW_OPENGL);
        if (!window) return 0;
        gl = SDL_GL_CreateContext(window);
        if (!gl) return 0;
    }
    SDL_GL_MakeCurrent(window, gl);
    enable_float_textures();
    if (!pm) {
        pm = projectm_create();
        if (!pm) return 0;
        projectm_set_fps(pm, 60);
    }
    resize_surface(w, h);
    return 1;
}

EMSCRIPTEN_KEEPALIVE
int pm_load(const char* text) {
    if (!pm || !text) return 0;
    projectm_load_preset_data(pm, text, false);
    return 1;
}

EMSCRIPTEN_KEEPALIVE
void pm_pcm(const float* samples, int count) {
    if (!pm || !samples || count <= 0) return;
    projectm_pcm_add_float(pm, samples, static_cast<unsigned int>(count), PROJECTM_MONO);
}

EMSCRIPTEN_KEEPALIVE
void pm_render() {
    if (!pm || !window || !gl) return;
    SDL_GL_MakeCurrent(window, gl);
    projectm_opengl_render_frame(pm);
    SDL_GL_SwapWindow(window);
}

}

int main(int argc, char** argv) {
    (void)argc;
    (void)argv;
    return 0;
}
