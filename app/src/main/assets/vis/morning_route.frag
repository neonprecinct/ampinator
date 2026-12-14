// SPDX-License-Identifier: GPL-3.0-or-later
#version 300 es
precision highp float;

// Morning Route. Pixel-snapped isometric street. Constants match the Kotlin driver.
// AX, AY, AZ are art-pixels per world unit. +Y is down the street (up-right on screen),
// +X is across the street toward the camera (down-right), +Z is up.

uniform vec2 uRes;
uniform float uTime;
uniform float uScroll;
uniform float uLevel;
uniform float uBass;
uniform float uWave[32];
uniform float uSpec[16];
uniform vec4 uFlight[4];
uniform vec4 uSpark[6];
uniform float uKind[6];
uniform vec2 uCrack[6];
uniform vec4 uBike;
uniform vec4 uObs[12];
uniform vec4 uObsExt[12];

out vec4 fragColor;

const float AX = 34.0;
const float AY = 50.0;
const float AZ = 54.0;
const float SPACING = 1.50;
const float FAR_FACE = -0.62;
const float NEAR_FACE = 1.02;
const float DEPTH = 0.82;
const float HOUSE_LEN = 0.92;
const float WALL = 0.58;
const float PEAK = 0.30;
const float BIKE_X = -0.24;
const float FLIGHT_DUR = 0.72;
const float BURST_LIFE = 0.58;
const float ARC = 0.86;
const float WIN_V0 = 0.56;
const float WIN_V1 = 0.80;
const float WIN_Z0 = 0.52;
const float WIN_Z1 = 0.88;

float hash11(float n) {
    return fract(sin(n * 127.1 + 311.7) * 43758.5453123);
}

float hash12(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

float segDist(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    float h = clamp(dot(p - a, ab) / max(dot(ab, ab), 1e-4), 0.0, 1.0);
    return length(p - a - ab * h);
}

bool cracked(float idx) {
    for (int i = 0; i < 6; i++) {
        if (uCrack[i].x > -100.0 && abs(uCrack[i].x - idx) < 0.25 && abs(uCrack[i].y - 1.0) < 0.25) {
            return true;
        }
    }
    return false;
}

vec3 windowNeon(float idx, float which) {
    float h = hash11(idx * 5.3 + which * 9.1);
    if (h < 0.25) return vec3(1.0, 0.28, 0.78);
    if (h < 0.50) return vec3(0.22, 0.96, 1.0);
    if (h < 0.75) return vec3(1.0, 0.58, 0.18);
    return vec3(0.70, 0.28, 1.0);
}

float pulse() {
    return 0.68 + 0.36 * uLevel + 0.24 * uBass;
}

vec3 glassColor(float idx, float which, float v, float w, float v0, float v1, float z0, float z1, bool smash) {
    if (smash) {
        vec3 col = vec3(0.025, 0.015, 0.045);
        float lx = (v - v0) / max(v1 - v0, 0.001);
        float ly = (w - z0) / max(z1 - z0, 0.001);
        if (abs(lx * 1.15 - ly) < 0.07 || abs(lx + ly * 0.7 - 0.82) < 0.06) col = vec3(0.55, 1.0, 1.0);
        if (abs(lx * 0.35 + ly - 0.48) < 0.055) col = vec3(1.0, 0.28, 0.78);
        return col;
    }
    vec3 g = windowNeon(idx, which) * pulse();
    float cx = (v0 + v1) * 0.5;
    float cz = (z0 + z1) * 0.5;
    if (abs(v - cx) < 0.012 || abs(w - cz) < 0.012) g *= 0.52;
    return g;
}

bool faceX(vec2 s, float x, float y0, float y1, float z0, float z1, out float v, out float w) {
    float ox = (y0 + x) * AX;
    float oy = (y0 - x) * AY;
    v = (s.x - ox) / AX;
    w = (s.y - oy - v * AY) / AZ;
    return v >= 0.0 && v <= (y1 - y0) && w >= z0 && w <= z1;
}

bool faceY(vec2 s, float y, float x0, float x1, float z0, float z1, out float u, out float w) {
    float ox = (y + x0) * AX;
    float oy = (y - x0) * AY;
    u = (s.x - ox) / AX;
    w = (s.y - oy + u * AY) / AZ;
    return u >= 0.0 && u <= (x1 - x0) && w >= z0 && w <= z1;
}

bool faceZ(vec2 s, float z, float x0, float x1, float y0, float y1, out float x, out float dy) {
    float sy = s.y - z * AZ;
    dy = 0.5 * (s.x / AX + sy / AY);
    x = 0.5 * (s.x / AX - sy / AY);
    return x >= x0 && x <= x1 && dy >= y0 && dy <= y1;
}

bool roofHit(vec2 s, float y0, float face, float ridge, out float u, out float v) {
    float qx = s.x / AX - y0 - face;
    float qy = (s.y - WALL * AZ) / AY - y0 + face;
    float denom = 2.0 * ridge - PEAK * AZ / AY;
    u = abs(denom) < 1e-4 ? 0.0 : (qx - qy) / denom;
    v = qx - u * ridge;
    return u >= -0.06 && u <= 1.04 && v >= -0.05 && v <= HOUSE_LEN + 0.05;
}

void drawHouse(vec2 s, float y0, float face, float idx, inout vec3 col, inout float solid) {
    float streetSign = face < 0.0 ? 1.0 : -1.0;
    float inward = -streetSign * DEPTH;
    float xLo = min(face, face + inward) - 0.08;
    float xHi = max(face, face + streetSign * 0.36) + 0.08;
    float yA = y0 - 0.1;
    float yB = y0 + HOUSE_LEN + 0.1;
    float zM = WALL + PEAK + 0.28;
    vec2 a = vec2((yA + xLo) * AX, (yA - xLo) * AY);
    vec2 b = vec2((yA + xHi) * AX, (yA - xHi) * AY);
    vec2 c = vec2((yB + xLo) * AX, (yB - xLo) * AY + zM * AZ);
    vec2 d = vec2((yB + xHi) * AX, (yB - xHi) * AY + zM * AZ);
    vec2 mn = min(min(a, b), min(c, d)) - vec2(4.0);
    vec2 mx = max(max(a, b), max(c, d)) + vec2(4.0);
    if (s.x < mn.x || s.x > mx.x || s.y < mn.y || s.y > mx.y) return;

    bool nearHouse = face > 0.0;
    float v;
    float w;
    float u;
    float x;
    float dy;

    float sideLo = min(face, face + inward);
    float sideHi = max(face, face + inward);
    if (faceY(s, y0, sideLo, sideHi, 0.0, WALL + PEAK + 0.02, u, w)) {
        float xx = sideLo + u;
        float dist = abs(xx - face);
        float k = 1.0 - abs(dist - DEPTH * 0.5) / max(DEPTH * 0.5, 0.001);
        float gz = WALL + PEAK * clamp(k, 0.0, 1.0);
        if (w <= gz + 0.01) {
            if (w <= WALL) {
                col = vec3(0.11, 0.07, 0.20) * (0.82 + 0.28 * clamp(w / WALL, 0.0, 1.0));
                float winU0 = DEPTH * 0.28;
                float winU1 = DEPTH * 0.58;
                if (dist >= winU0 && dist <= winU1 && w >= WIN_Z0 * WALL && w <= WIN_Z1 * WALL) {
                    bool closed = hash11(idx + 19.0) > 0.72;
                    col = closed ? vec3(0.05, 0.03, 0.09) : glassColor(idx, 2.0, dist, w, winU0, winU1, WIN_Z0 * WALL, WIN_Z1 * WALL, false);
                }
            } else {
                col = vec3(0.16, 0.09, 0.26);
            }
            solid = 1.0;
        }
    }

    if (faceX(s, face, y0, y0 + HOUSE_LEN, 0.0, WALL, v, w)) {
        col = vec3(0.38, 0.18, 0.55) * (0.70 + 0.45 * clamp(w / WALL, 0.0, 1.0));
        if (w < 0.045) col *= 0.72;
        if (w > WALL - 0.035) col = vec3(0.08, 0.04, 0.12);
        float l0 = 0.10 * HOUSE_LEN;
        float l1 = 0.38 * HOUSE_LEN;
        float r0 = WIN_V0 * HOUSE_LEN;
        float r1 = WIN_V1 * HOUSE_LEN;
        float z0 = WIN_Z0 * WALL;
        float z1 = WIN_Z1 * WALL;
        float pad = 0.028;
        bool smash = nearHouse && cracked(idx);
        if (v >= l0 - pad && v <= l1 + pad && w >= z0 - pad && w <= z1 + pad) {
            if (v >= l0 && v <= l1 && w >= z0 && w <= z1) col = glassColor(idx, 0.0, v, w, l0, l1, z0, z1, false);
            else col = mix(col, windowNeon(idx, 0.0) * pulse(), 0.42);
        }
        if (v >= r0 - pad && v <= r1 + pad && w >= z0 - pad && w <= z1 + pad) {
            if (v >= r0 && v <= r1 && w >= z0 && w <= z1) col = glassColor(idx, 1.0, v, w, r0, r1, z0, z1, smash);
            else if (!smash) col = mix(col, windowNeon(idx, 1.0) * pulse(), 0.42);
        }
        float d0 = 0.40 * HOUSE_LEN;
        float d1 = 0.58 * HOUSE_LEN;
        if (v >= d0 && v <= d1 && w >= 0.02 && w <= 0.27) {
            col = vec3(0.09, 0.035, 0.07);
            if (w > 0.215 && w < 0.26 && v > d0 + 0.035 && v < d1 - 0.035) col = vec3(1.0, 0.74, 0.28) * (0.75 + 0.25 * uBass);
        }
        solid = 1.0;
    }

    float ridge = inward * 0.5;
    if (roofHit(s, y0, face, ridge, u, v)) {
        col = vec3(0.07, 0.035, 0.11);
        if (u < 0.10) col = vec3(0.16, 0.09, 0.24);
        if (u > 0.92) col = vec3(0.20, 0.12, 0.30);
        float shingle = fract((v + u) * 9.0);
        if (shingle > 0.86) col += vec3(0.025, 0.015, 0.04);
        solid = 1.0;
    }

    if (hash11(idx * 4.2) > 0.58) {
        float cx = face + inward * 0.46;
        float cy0 = y0 + 0.58 * HOUSE_LEN;
        float cy1 = cy0 + 0.14;
        float cz0 = WALL + PEAK * 0.55;
        float cz1 = cz0 + 0.24;
        float x0 = min(cx - 0.06, cx + 0.06);
        float x1 = max(cx - 0.06, cx + 0.06);
        if (faceX(s, cx + 0.06 * sign(streetSign), cy0, cy1, cz0, cz1, v, w) ||
            faceY(s, cy0, x0, x1, cz0, cz1, u, w) ||
            faceZ(s, cz1, x0, x1, cy0, cy1, x, dy)) {
            col = vec3(0.10, 0.055, 0.14);
            if (faceZ(s, cz1, x0 + 0.015, x1 - 0.015, cy0 + 0.02, cy1 - 0.02, x, dy)) col = vec3(0.03, 0.015, 0.04);
            solid = 1.0;
        }
    }

    float stepY0 = y0 + 0.36 * HOUSE_LEN;
    float stepY1 = y0 + 0.64 * HOUSE_LEN;
    for (int i = 0; i < 3; i++) {
        float reach = 0.10 + float(i) * 0.10;
        float zTop = 0.20 - float(i) * 0.06;
        float outer = face + streetSign * reach;
        float sx0 = min(face, outer);
        float sx1 = max(face, outer);
        vec3 stepCol = vec3(0.24, 0.16, 0.34) * (0.85 + 0.08 * float(i));
        if (faceZ(s, zTop, sx0, sx1, stepY0, stepY1, x, dy)) {
            col = stepCol;
            solid = 1.0;
        }
        if (faceX(s, outer, stepY0, stepY1, 0.0, zTop, v, w)) {
            col = stepCol * 0.78;
            solid = 1.0;
        }
        if (faceY(s, stepY0, sx0, sx1, 0.0, zTop, u, w)) {
            col = stepCol * 0.68;
            solid = 1.0;
        }
    }

    float awning = nearHouse ? 0.28 : 0.16;
    float roofZ = nearHouse ? 0.46 : 0.40;
    float outerA = face + streetSign * awning;
    float ax0 = min(face, outerA);
    float ax1 = max(face, outerA);
    float ay0 = y0 + 0.30 * HOUSE_LEN;
    float ay1 = y0 + 0.70 * HOUSE_LEN;
    if (faceZ(s, roofZ, ax0, ax1, ay0, ay1, x, dy)) {
        col = vec3(0.09, 0.045, 0.14);
        solid = 1.0;
    }
    if (faceX(s, outerA, ay0, ay1, roofZ - 0.04, roofZ, v, w)) {
        col = vec3(0.18, 0.10, 0.28);
        solid = 1.0;
    }
    if (nearHouse) {
        for (int cix = 0; cix < 2; cix++) {
            float cy = cix == 0 ? ay0 : ay1 - 0.07;
            float cx0 = min(outerA, outerA - streetSign * 0.06);
            float cx1 = max(outerA, outerA - streetSign * 0.06);
            if (faceX(s, outerA, cy, cy + 0.07, 0.08, roofZ, v, w) ||
                faceY(s, cy, cx0, cx1, 0.08, roofZ, u, w)) {
                col = vec3(0.20, 0.12, 0.32);
                solid = 1.0;
            }
        }
    }

    for (int bush = 0; bush < 2; bush++) {
        float by = y0 + (bush == 0 ? 0.16 : 0.74) * HOUSE_LEN;
        float bx = face + streetSign * (0.12 + 0.10 * hash11(idx + float(bush) * 2.7));
        vec2 center = vec2((by + bx) * AX, (by - bx) * AY + 3.2);
        float bd = length(s - center);
        if (bd < 3.8) {
            col = vec3(0.04, 0.14, 0.11);
            float h = hash11(idx * 3.0 + float(bush) * 8.0);
            vec3 dotCol = h > 0.66 ? vec3(1.0, 0.78, 0.22) : (h > 0.33 ? vec3(1.0, 0.38, 0.68) : vec3(0.30, 0.95, 1.0));
            if (length(s - (center + vec2(1.2, 1.0))) < 1.15) col = dotCol;
            solid = 1.0;
        }
    }

    float fenceX = face + streetSign * 0.24;
    float fdy = s.x / AX - fenceX;
    float fz = (s.y - (fdy - fenceX) * AY) / AZ;
    float local = fdy - y0;
    if (local > -0.02 && local < HOUSE_LEN + 0.04 && !(local > 0.34 * HOUSE_LEN && local < 0.68 * HOUSE_LEN)) {
        float pn = floor(local / 0.10 + 0.5);
        float postDy = y0 + pn * 0.10;
        float postSx = (postDy + fenceX) * AX;
        if (abs(s.x - postSx) < 1.45 && fz > 0.0 && fz < 0.28 && abs(fdy - postDy) < 0.07) {
            col = vec3(0.86, 0.89, 0.96);
            if (fz > 0.155) col = vec3(1.0, 0.82, 0.90);
            solid = 1.0;
        }
    }
}

vec3 groundAt(float x, float dy) {
    vec3 grass = vec3(0.035, 0.085, 0.070) * (0.82 + 0.28 * hash12(floor(vec2(x, dy) * 2.4)));
    vec3 walk = vec3(0.15, 0.13, 0.20);
    if (fract(dy * 2.2) < 0.07) walk = vec3(0.20, 0.18, 0.28);
    vec3 road = vec3(0.055, 0.048, 0.085) * (0.88 + 0.18 * hash12(floor(vec2(x, dy) * 1.7)));
    vec3 col;
    if (x < -0.34) col = grass;
    else if (x < 0.04) col = walk;
    else if (x < 0.86) col = road;
    else if (x < 1.02) col = walk;
    else col = grass * 0.9;

    if (x > 0.04 && x < 0.86) {
        float dash = fract(dy * 1.25);
        if (dash < 0.55 && (abs(x - 0.36) < 0.016 || abs(x - 0.46) < 0.016)) {
            col = vec3(0.30, 0.24, 0.09);
        }
        if (abs(x - 0.04) < 0.016 || abs(x - 0.86) < 0.016) col = vec3(0.28, 0.26, 0.40);
    }

    bool yard = (x > -1.48 && x < -0.42) || (x > 1.34 && x < 2.15);
    if (yard) {
        vec2 cell = floor(vec2(x, dy) * 5.0);
        float h = hash12(cell + 4.0);
        vec2 f = fract(vec2(x, dy) * 5.0);
        if (h > 0.84 && abs(f.x - 0.5) < 0.16 && abs(f.y - 0.5) < 0.16) {
            col = h > 0.94 ? vec3(1.0, 0.78, 0.25) : (h > 0.89 ? vec3(1.0, 0.40, 0.70) : vec3(0.25, 0.95, 1.0));
        }
    }
    return col;
}

vec2 worldToS(vec3 w) {
    float dy = w.y - uScroll;
    return vec2((dy + w.x) * AX, (dy - w.x) * AY + w.z * AZ);
}

void paperAt(vec2 s, vec3 pos, float ang, float scale, float alpha, inout vec3 col) {
    vec2 c = worldToS(pos);
    vec2 r = s - c;
    float ca = cos(ang);
    float sa = sin(ang);
    vec2 q = vec2(ca * r.x + sa * r.y, -sa * r.x + ca * r.y);
    float hx = 11.0 * scale;
    float hy = 7.0 * scale;
    if (abs(q.x) < hx && abs(q.y) < hy) {
        vec3 paper = vec3(1.0, 0.70, 0.32);
        float stripe = abs(q.y);
        if (mod(stripe + 1.5, 1.7) < 0.28 || abs(q.y) < 0.22) paper *= 0.72;
        if (abs(abs(q.x) - hx) < 0.45 || abs(abs(q.y) - hy) < 0.4) paper = vec3(1.0, 0.88, 0.55);
        col = mix(col, paper, alpha);
    } else if (abs(q.x) < hx + 2.2 && abs(q.y) < hy + 2.2) {
        col = mix(col, vec3(1.0, 0.48, 0.12), 0.28 * alpha);
    }
}

void stroke(vec2 s, vec2 a, vec2 b, float w, vec3 c, inout vec3 col) {
    if (segDist(s, a, b) < w) col = c;
}

vec3 paintOf(float hue) {
    float h = fract(hue);
    if (h < 0.25) return vec3(1.0, 0.30, 0.62);
    if (h < 0.50) return vec3(0.28, 0.86, 1.0);
    if (h < 0.75) return vec3(1.0, 0.58, 0.18);
    return vec3(0.66, 0.30, 1.0);
}

void wheelAt(vec2 s, vec2 c, float rad, float ang, vec3 rim, inout vec3 col) {
    float d = length(s - c);
    if (d > rad + 2.6) return;
    vec2 fwd = normalize(vec2(AX, AY));
    if (abs(d - rad) < 1.55) {
        col = rim;
    } else if (d < rad) {
        col = vec3(0.045, 0.025, 0.08);
        for (int k = 0; k < 4; k++) {
            float a = -ang + float(k) * 1.5707963;
            vec2 dir = fwd * cos(a) + vec2(0.0, 1.0) * sin(a);
            if (segDist(s, c, c + dir * (rad - 1.7)) < 0.95) col = vec3(0.88, 0.92, 1.0);
        }
        if (d < 1.8) col = vec3(0.80, 0.84, 0.94);
    } else {
        col = mix(col, rim, (1.0 - (d - rad) / 2.6) * 0.55);
    }
}

void legAt(vec2 s, vec2 hip, vec2 foot, vec3 cloth, inout vec3 col) {
    vec2 delta = foot - hip;
    float reach = length(delta);
    vec2 n = reach > 0.25 ? vec2(-delta.y, delta.x) / reach : vec2(0.0, 1.0);
    float bend = 7.4 * clamp(1.45 - reach / 22.0, 0.22, 1.0);
    vec2 knee = (hip + foot) * 0.5 + n * bend;
    stroke(s, hip, knee, 2.55, cloth, col);
    stroke(s, knee, foot, 2.15, cloth * 0.86, col);
}

void drawBike(vec2 s, inout vec3 col) {
    vec2 fwd = normalize(vec2(AX, AY));
    vec2 side = vec2(-fwd.y, fwd.x);
    float pedal = uBike.y;
    float spin = uBike.z;
    float lean = uBike.w;
    vec2 bike = vec2(uBike.x * AX, -uBike.x * AY);
    vec2 bob = vec2(0.0, sin(pedal * 2.0) * 1.2);
    vec2 leanOff = side * lean * 5.5;
    vec2 rear = bike + fwd * -12.0 + vec2(0.0, 9.0);
    vec2 front = bike + fwd * 14.0 + vec2(0.0, 9.0);
    vec2 shadow = s - (bike + vec2(1.5, -1.0));
    if (dot(shadow, shadow / vec2(46.0, 13.0)) < 1.0) col *= 0.72;
    for (int streak = 0; streak < 5; streak++) {
        vec2 a = rear - fwd * (12.0 + float(streak) * 6.5) + side * float(streak - 2) * 1.5;
        vec2 b = a - fwd * 7.0;
        float d = segDist(s, a, b);
        if (d < 1.05) col = mix(col, vec3(0.35, 0.95, 1.0), 0.78 - float(streak) * 0.10);
    }
    wheelAt(s, rear, 8.4, spin, vec3(0.82, 0.36, 1.0), col);
    wheelAt(s, front, 8.4, spin, vec3(0.25, 0.96, 1.0), col);
    vec2 bb = mix(rear, front, 0.42);
    stroke(s, rear + vec2(0.0, 1.0), front + vec2(0.0, 1.0), 1.35, vec3(0.20, 0.22, 0.38), col);
    vec2 seat = bb + fwd * -4.2 + vec2(0.0, 8.4) + bob;
    vec2 bars = front + vec2(-1.6, 12.0) + leanOff * 0.35;
    stroke(s, rear + vec2(0.0, 2.0), seat, 1.35, vec3(0.24, 0.18, 0.40), col);
    stroke(s, bb, bars, 1.25, vec3(0.28, 0.24, 0.44), col);
    stroke(s, bars - side * 5.2, bars + side * 4.4, 1.25, vec3(0.40, 0.96, 1.0), col);
    vec2 hip = seat + vec2(0.0, 1.6) + leanOff * 0.45;
    vec2 pedA = bb + fwd * cos(pedal) * 7.4 + vec2(0.0, 1.0) * sin(pedal) * 6.0;
    vec2 pedB = bb + fwd * cos(pedal + 3.14159265) * 7.4 + vec2(0.0, 1.0) * sin(pedal + 3.14159265) * 6.0;
    vec2 torso = hip + vec2(-1.2, 5.5) + leanOff * 0.35;
    vec2 tq = s - torso;
    vec2 taxis = vec2(dot(tq, side), dot(tq, vec2(0.0, 1.0)));
    if (abs(taxis.x) < 4.8 && taxis.y > -1.2 && taxis.y < 12.5) {
        bool edge = abs(taxis.x) > 3.4 || taxis.y > 10.8 || taxis.y < 0.2;
        col = edge ? vec3(0.58, 0.40, 0.95) : vec3(0.15, 0.08, 0.28);
    }
    stroke(s, torso + vec2(0.8, 3.0), bars, 1.35, vec3(0.22, 0.13, 0.40), col);
    vec2 head = torso + vec2(0.2, 14.2) + leanOff * 0.15;
    float hd = length(s - head);
    if (hd < 5.0) col = hd > 3.6 ? vec3(0.60, 0.42, 0.98) : vec3(0.12, 0.06, 0.22);
    if (length(s - (head + side * 1.3 + vec2(0.4, 0.4))) < 1.15) col = vec3(0.55, 1.0, 1.0);
    legAt(s, hip + side * 1.6, pedB, vec3(0.42, 0.28, 0.72), col);
    legAt(s, hip - side * 1.2, pedA, vec3(0.72, 0.58, 1.0), col);
    stroke(s, bb, pedB, 1.2, vec3(0.42, 0.46, 0.56), col);
    stroke(s, bb, pedA, 1.25, vec3(0.78, 0.82, 0.90), col);
    if (length(s - bb) < 1.9) col = vec3(0.86, 0.88, 0.96);
    stroke(s, pedB - side * 2.7, pedB + side * 2.7, 1.3, vec3(0.70, 0.46, 0.16), col);
    stroke(s, pedA - side * 2.7, pedA + side * 2.7, 1.35, vec3(1.0, 0.84, 0.32), col);
}

void drawCar(vec2 s, vec4 o, vec4 e, inout vec3 col, inout float solid) {
    float x = o.x;
    float dy = o.y - uScroll;
    float hx = e.x;
    float hy = e.y;
    float vy = e.w;
    vec2 c0 = worldToS(vec3(x - hx, o.y - hy, 0.0));
    vec2 c1 = worldToS(vec3(x + hx, o.y + hy, 0.36));
    vec2 mn = min(c0, c1) - vec2(10.0);
    vec2 mx = max(max(c0, c1), worldToS(vec3(x, o.y, 0.36))) + vec2(10.0);
    if (s.x < mn.x || s.x > mx.x || s.y < mn.y || s.y > mx.y) return;
    vec3 paint = paintOf(o.w);
    if (o.z < 0.5) paint = mix(paint, vec3(0.16, 0.08, 0.24), 0.35);
    float x0 = x - hx;
    float x1 = x + hx;
    float y0 = dy - hy;
    float y1 = dy + hy;
    vec2 sh = worldToS(vec3(x, o.y, 0.0)) + vec2(2.0, -1.5);
    vec2 q = (s - sh) / vec2(hx * AX * 1.15, 6.5);
    if (dot(q, q) < 1.0) col *= 0.78;
    float u;
    float w;
    float v;
    float xx;
    float yy;
    vec3 sideCol = paint * 0.78;
    vec3 noseCol = paint * 0.62;
    if (faceY(s, y0, x0, x1, 0.04, 0.20, u, w)) {
        col = noseCol;
        if (w > 0.10 && w < 0.17 && (u < 0.07 || u > (x1 - x0) - 0.07)) {
            col = vy < -0.05 ? vec3(1.0, 0.92, 0.55) : vec3(1.0, 0.22, 0.28);
        }
        solid = 1.0;
    }
    if (faceX(s, x1, y0, y1, 0.04, 0.20, v, w)) {
        col = sideCol;
        float span = max(y1 - y0, 0.001);
        float cabin0 = span * 0.38;
        float cabin1 = span * 0.78;
        if (v > cabin0 && v < cabin1 && w > 0.09 && w < 0.18) col = vec3(0.04, 0.10, 0.14);
        solid = 1.0;
    }
    float rx0 = x0 + hx * 0.28;
    float rx1 = x1 - hx * 0.18;
    float ry0 = y0 + hy * 0.42;
    float ry1 = y1 - hy * 0.18;
    if (faceZ(s, 0.20, x0, x1, y0, ry0, xx, yy)) {
        col = paint * 0.95;
        solid = 1.0;
    }
    if (faceZ(s, 0.31, rx0, rx1, ry0, ry1, xx, yy)) {
        col = paint * 0.55;
        float glass = (xx - rx0) / max(rx1 - rx0, 0.001);
        if (glass > 0.15 && glass < 0.82) col = vec3(0.10, 0.28, 0.34);
        solid = 1.0;
    }
    if (faceX(s, rx1, ry0, ry1, 0.20, 0.31, v, w)) {
        col = vec3(0.05, 0.16, 0.20);
        solid = 1.0;
    }
    if (faceY(s, ry0, rx0, rx1, 0.20, 0.31, u, w)) {
        col = vy < -0.05 ? vec3(0.55, 0.85, 0.95) : paint * 0.4;
        solid = 1.0;
    }
    vec2 fwd = normalize(vec2(AX, AY));
    for (int k = 0; k < 4; k++) {
        float sx = k < 2 ? x0 + hx * 0.28 : x1 - hx * 0.28;
        float sy = (k % 2 == 0) ? o.y - hy * 0.62 : o.y + hy * 0.62;
        vec2 p = worldToS(vec3(sx, sy, 0.045));
        float d = length(s - p);
        if (d < 2.5) col = vec3(0.05, 0.04, 0.07);
        else if (d < 3.6) col = vec3(0.18, 0.18, 0.22);
        if (o.z > 0.5 && d < 3.4) {
            float a = e.z + float(k);
            vec2 dir = fwd * cos(a) + vec2(0.0, 1.0) * sin(a);
            if (segDist(s, p - dir * 2.2, p + dir * 2.2) < 0.7) col = vec3(0.65, 0.68, 0.74);
        }
    }
}

void drawPed(vec2 s, vec4 o, vec4 e, inout vec3 col) {
    vec2 fwd = normalize(vec2(AX, AY));
    float face = e.w < -0.02 ? -1.0 : 1.0;
    vec2 feet = worldToS(vec3(o.x, o.y, 0.0));
    float stride = sin(e.z);
    vec2 hip = feet + vec2(0.0, 10.2);
    vec2 lfoot = feet + fwd * face * stride * 3.6 + vec2(-1.8, 0.0);
    vec2 rfoot = feet - fwd * face * stride * 3.6 + vec2(1.6, 0.0);
    vec2 lk = (hip + lfoot) * 0.5 + vec2(-2.2, 1.4);
    vec2 rk = (hip + rfoot) * 0.5 + vec2(2.0, 1.4);
    stroke(s, hip + vec2(-1.2, 0.0), lk, 1.45, vec3(0.10, 0.06, 0.16), col);
    stroke(s, lk, lfoot, 1.3, vec3(0.10, 0.06, 0.16), col);
    stroke(s, hip + vec2(1.2, 0.0), rk, 1.45, vec3(0.16, 0.09, 0.24), col);
    stroke(s, rk, rfoot, 1.3, vec3(0.16, 0.09, 0.24), col);
    vec3 jacket = paintOf(o.w);
    vec2 body = hip + vec2(0.0, 6.0);
    vec2 bq = s - body;
    if (abs(bq.x) < 4.8 && bq.y > -5.2 && bq.y < 7.4) {
        col = abs(bq.x) > 3.1 ? jacket * 1.15 : jacket * 0.72;
    }
    vec2 handL = hip + vec2(-3.4, 3.0) + fwd * face * stride * 2.4;
    vec2 handR = hip + vec2(3.2, 3.0) - fwd * face * stride * 2.4;
    stroke(s, hip + vec2(-2.0, 4.5), handL, 1.15, jacket * 0.85, col);
    stroke(s, hip + vec2(2.0, 4.5), handR, 1.15, jacket * 0.85, col);
    vec2 head = hip + vec2(0.2, 14.6);
    float hd = length(s - head);
    if (hd < 4.3) col = hd > 3.1 ? jacket : vec3(0.95, 0.74, 0.62);
}

void drawDog(vec2 s, vec4 o, vec4 e, inout vec3 col) {
    vec2 fwd = normalize(vec2(AX, AY));
    vec2 side = vec2(-fwd.y, fwd.x);
    float chasing = e.w > 0.25 ? 1.0 : 0.0;
    float face = 1.0;
    if (chasing > 0.5 && o.y > uScroll) face = -1.0;
    else if (chasing < 0.5 && e.w < -0.02) face = -1.0;
    vec2 c = worldToS(vec3(o.x, o.y, 0.0)) + vec2(0.0, 3.2);
    vec3 fur = mix(vec3(1.0, 0.62, 0.22), vec3(0.92, 0.88, 0.96), smoothstep(0.45, 0.75, o.w));
    if (chasing > 0.5) fur = mix(fur, vec3(1.0, 0.85, 0.45), 0.25);
    vec2 rel = s - c;
    float along = dot(rel, fwd) * face;
    float across = dot(rel, side);
    if (abs(along) < 10.0 && abs(across) < 4.6 && rel.y > -5.0) {
        col = (abs(along) > 6.6 || abs(across) > 2.8) ? fur * 0.72 : fur;
    }
    vec2 head = c + fwd * face * 8.6 + vec2(0.0, 3.0);
    if (length(s - head) < 4.3) col = length(s - head) > 3.2 ? fur * 0.8 : fur;
    if (length(s - (head + fwd * face * 2.4)) < 1.15) col = vec3(0.15, 0.08, 0.08);
    vec2 ear = head + vec2(-1.6, 2.6);
    if (length(s - ear) < 1.5) col = fur * 0.7;
    for (int k = 0; k < 2; k++) {
        float ph = e.z + float(k) * 3.14159;
        vec2 hip = c + fwd * face * (float(k) * 5.0 - 2.5) + vec2(0.0, -1.0);
        vec2 paw = hip + vec2(0.0, -3.4) + fwd * face * sin(ph) * 2.8;
        stroke(s, hip, paw, 1.15, fur * 0.55, col);
    }
    vec2 tail = c - fwd * face * 7.5 + vec2(0.0, 4.5 + sin(e.z * 2.0) * 1.6);
    stroke(s, c - fwd * face * 5.5 + vec2(0.0, 2.0), tail, 1.05, fur * 0.8, col);
    if (chasing > 0.5) {
        vec2 a = c - fwd * face * 10.0;
        if (segDist(s, a, a - fwd * face * 5.0) < 0.9) col = mix(col, vec3(1.0, 0.75, 0.35), 0.8);
    }
}

void drawObstacleLayer(vec2 s, float wantBehind, inout vec3 col, inout float solid) {
    for (int i = 0; i < 12; i++) {
        if (uObs[i].z < 0.0) continue;
        float behind = (uObs[i].y - uScroll) < -0.22 ? 1.0 : 0.0;
        if (abs(behind - wantBehind) > 0.5) continue;
        if (uObs[i].z < 1.5) drawCar(s, uObs[i], uObsExt[i], col, solid);
        else if (uObs[i].z < 2.5) drawPed(s, uObs[i], uObsExt[i], col);
        else drawDog(s, uObs[i], uObsExt[i], col);
    }
}

void main() {
    float art = max(2.0, floor(min(uRes.x, uRes.y) / 150.0));
    vec2 resA = floor(uRes / art);
    vec2 p = floor(gl_FragCoord.xy / art) - resA * 0.5;
    float aspect = uRes.x / max(uRes.y, 1.0);
    vec2 frac = vec2(0.26, 0.40);
    if (aspect > 1.25) frac = vec2(0.34, 0.42);
    else if (aspect > 0.72) frac = vec2(0.24, 0.46);
    vec2 desired = (frac - 0.5) * resA;
    vec2 bikeS = vec2(BIKE_X * AX, -BIKE_X * AY);
    vec2 cam = desired - bikeS;
    vec2 s = p - cam;

    float gy = 0.5 * (s.x / AX + s.y / AY);
    float gx = 0.5 * (s.x / AX - s.y / AY);
    bool onGround = gx > -2.05 && gx < 2.65 && gy > -2.6 && gy < 8.0;

    vec2 starP = p + vec2(AX, AY) * uScroll * 0.18;
    float gsky = clamp(p.y / max(resA.y, 1.0) + 0.35, 0.0, 1.0);
    vec3 col = mix(vec3(0.055, 0.025, 0.09), vec3(0.012, 0.0, 0.035), gsky);
    vec2 nebC = vec2(-resA.x * 0.18, resA.y * 0.22);
    float neb = exp(-dot(starP - nebC, starP - nebC) / 2600.0);
    col += vec3(0.20, 0.05, 0.28) * neb;
    vec2 neb2 = vec2(resA.x * 0.05, resA.y * 0.05);
    col += vec3(0.10, 0.03, 0.16) * exp(-dot(starP - neb2, starP - neb2) / 4200.0);
    vec2 cell = floor(starP / 9.0);
    vec2 f = fract(starP / 9.0);
    float h = hash12(cell);
    vec2 sc = vec2(hash12(cell + 1.7), hash12(cell + 8.2));
    if (h > 0.72 && abs(f.x - sc.x) < 0.07 && abs(f.y - sc.y) < 0.07) {
        float tw = 0.72 + 0.28 * sin(uTime * 2.2 + h * 30.0);
        col = vec3(0.75, 0.82, 1.0) * tw * (h > 0.96 ? 1.0 : 0.7);
    }

    if (onGround) col = groundAt(gx, gy);

    float solid = 0.0;
    int baseI = int(floor(uScroll / SPACING));
    for (int k = 9; k >= -2; k--) {
        float idx = float(baseI + k);
        float y0 = idx * SPACING - uScroll;
        if (y0 > -1.3 && y0 < 6.8) drawHouse(s, y0, FAR_FACE, idx, col, solid);
        if (y0 > 0.20 && y0 < 3.15) drawHouse(s, y0, NEAR_FACE, idx, col, solid);
    }

    if (solid < 0.5) {
        float W0 = -1.35;
        float W1 = 5.8;
        float fidx = (gy - W0) / (W1 - W0) * 31.0;
        int i0 = int(clamp(floor(fidx), 0.0, 30.0));
        float best = 12.0;
        for (int k = -2; k <= 2; k++) {
            int i = i0 + k;
            if (i < 0 || i > 30) continue;
            float d0 = W0 + float(i) * (W1 - W0) / 31.0;
            float d1 = W0 + float(i + 1) * (W1 - W0) / 31.0;
            float x0 = 0.045 + uWave[i] * 0.10;
            float x1 = 0.045 + uWave[i + 1] * 0.10;
            vec2 a = vec2((d0 + x0) * AX, (d0 - x0) * AY + 0.03 * AZ);
            vec2 b = vec2((d1 + x1) * AX, (d1 - x1) * AY + 0.03 * AZ);
            best = min(best, segDist(s, a, b));
        }
        if (best < 6.5) {
            if (best < 1.15) col = vec3(0.85, 1.0, 1.0);
            else if (best < 2.3) col = vec3(0.15, 0.90, 1.0);
            else col = mix(col, vec3(0.04, 0.42, 0.55), (1.0 - (best - 2.3) / 4.2) * 0.85);
        }
    }

    drawObstacleLayer(s, 0.0, col, solid);
    drawBike(s, col);

    for (int i = 0; i < 4; i++) {
        float age = uFlight[i].w;
        if (age < 0.0) continue;
        float t = clamp(age / FLIGHT_DUR, 0.0, 1.0);
        vec3 start = vec3(uBike.x + 0.05, uScroll + 0.12, 0.42);
        vec3 endp = uFlight[i].xyz;
        for (int g = 3; g >= 0; g--) {
            float tg = t - float(g) * 0.15;
            if (tg <= 0.02) continue;
            vec3 pos = mix(start, endp, clamp(tg, 0.0, 1.0));
            pos.z += sin(clamp(tg, 0.0, 1.0) * 3.14159265) * ARC;
            float ang = tg * 7.2 + float(i) * 1.4 - float(g) * 1.15;
            float alpha = g == 0 ? 1.0 : (0.72 - float(g) * 0.12);
            paperAt(s, pos, ang, 1.0 - float(g) * 0.08, alpha, col);
            if (g > 0) {
                vec2 sp = worldToS(pos);
                if (length(s - sp) < 1.15) col = vec3(1.0, 0.86, 0.45);
            }
        }
    }

    drawObstacleLayer(s, 1.0, col, solid);

    float fenceX = 1.46;
    float fdy = s.x / AX - fenceX;
    float fz = (s.y - (fdy - fenceX) * AY) / AZ;
    if (fdy > -1.9 && fdy < 0.72) {
        if (fz > 0.045 && fz < 0.09) {
            col = vec3(0.95, 0.82, 0.92);
            solid = 1.0;
        }
        float worldY = fdy + uScroll;
        float n = floor(worldY / 0.18 + 0.5);
        float postDy = n * 0.18 - uScroll;
        float postSx = (postDy + fenceX) * AX;
        float band = mod(mod(n, 16.0) + 16.0, 16.0);
        float spec = uSpec[int(band)];
        float height = 0.18 + spec * 1.15;
        if (abs(s.x - postSx) < 2.4 && abs(fdy - postDy) < 0.08 && fz > 0.0 && fz < height) {
            float ci = mod(mod(n, 4.0) + 4.0, 4.0);
            vec3 post = vec3(1.0, 0.55, 0.16);
            if (ci > 0.5) post = vec3(1.0, 0.25, 0.78);
            if (ci > 1.5) post = vec3(0.68, 0.26, 1.0);
            if (ci > 2.5) post = vec3(0.20, 0.92, 1.0);
            float kk = clamp(fz / max(height, 0.08), 0.0, 1.0);
            col = post * (0.42 + 0.75 * kk);
            if (fz > height - 0.04) col = min(post * 1.25, vec3(1.0));
            float glow = abs(s.x - postSx);
            if (glow > 1.15) col = mix(post * 0.55, col, 0.35);
            solid = 1.0;
        }
    }

    for (int i = 0; i < 6; i++) {
        float age = uSpark[i].w;
        if (age < 0.0) continue;
        float life = clamp(1.0 - age / BURST_LIFE, 0.0, 1.0);
        float kind = uKind[i];
        for (int p = 0; p < 9; p++) {
            float fi = float(p);
            float ang = fi * 0.70 + 0.35;
            vec3 off;
            if (kind < 0.5) {
                off = vec3(cos(ang) * 0.85, sin(ang) * 0.28, 0.25 + abs(sin(ang * 2.0)) * 0.95) * age;
            } else {
                off = vec3(cos(ang) * 1.55, sin(ang) * 0.55, 0.70 + 0.35 * sin(fi)) * age * 1.6;
                off.z -= age * age * 1.7;
            }
            vec3 pos = uSpark[i].xyz + off;
            vec2 sp = worldToS(pos);
            vec2 vel = worldToS(pos + vec3(cos(ang), sin(ang) * 0.2, kind < 0.5 ? 0.4 : 0.2) * 0.08) - sp;
            vec2 dir = length(vel) < 0.2 ? vec2(1.0, 0.2) : normalize(vel);
            vec2 rel = s - sp;
            float along = dot(rel, dir);
            float side = dot(rel, vec2(-dir.y, dir.x));
            if (kind < 0.5) {
                float d = length(rel);
                if (d < 1.35) col = vec3(1.0, 0.92, 0.55);
                else if (d < 2.8) col = mix(col, vec3(1.0, 0.72, 0.20), 0.75 * life);
            } else if (abs(along) < (3.6 + life * 2.0) && abs(side) < 1.15) {
                col = mod(fi, 2.0) < 0.5 ? vec3(0.40, 1.0, 0.96) : vec3(1.0, 0.28, 0.82);
            }
        }
    }

    float scan = 0.945 + 0.055 * sin(gl_FragCoord.y * 3.14159265);
    vec2 uv = gl_FragCoord.xy / uRes;
    float vig = smoothstep(1.22, 0.28, length((uv - 0.5) * vec2(1.02, 0.90)));
    col *= scan * mix(0.88, 1.0, vig);
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
