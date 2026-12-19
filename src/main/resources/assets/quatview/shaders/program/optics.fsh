#version 150

// Multi-mode optical post-processing fragment shader shared by the main viewport and PiP FBO.
// Modes (VisionMode uniform): 0=OFF, 1=FLIR_WHOT, 2=FLIR_IRON, 3=DEPTH, 4=SOBEL.

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;

uniform vec2 OutSize;
uniform float VisionMode;
uniform float Time;
uniform float NearPlane;
uniform float FarPlane;

in vec2 texCoord;
in vec2 oneTexel;

out vec4 fragColor;

// ITU-R BT.709 relative luminance weights matching human photopic eye sensitivity
float luminance(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// Inverts perspective projection depth compression (non-linear [0,1] Z-buffer -> linear view distance in blocks).
// Necessary because raw hardware depth packs ~90% of its precision into the first few blocks.
float linearizeDepth(float rawDepth) {
    float zNdc = rawDepth * 2.0 - 1.0;
    return (2.0 * NearPlane * FarPlane) / (FarPlane + NearPlane - zNdc * (FarPlane - NearPlane));
}

// Dual-channel 3x3 Sobel convolution combining luminance gradients and depth discontinuities.
// Luminance edges catch surface texture detail; depth edges catch crisp 3D silhouettes even on uniform colors.
float computeSobel(vec2 uv) {
    float lTL = luminance(texture(DiffuseSampler, uv + vec2(-oneTexel.x,  oneTexel.y)).rgb);
    float lT  = luminance(texture(DiffuseSampler, uv + vec2( 0.0,         oneTexel.y)).rgb);
    float lTR = luminance(texture(DiffuseSampler, uv + vec2( oneTexel.x,  oneTexel.y)).rgb);
    float lL  = luminance(texture(DiffuseSampler, uv + vec2(-oneTexel.x,  0.0       )).rgb);
    float lR  = luminance(texture(DiffuseSampler, uv + vec2( oneTexel.x,  0.0       )).rgb);
    float lBL = luminance(texture(DiffuseSampler, uv + vec2(-oneTexel.x, -oneTexel.y)).rgb);
    float lB  = luminance(texture(DiffuseSampler, uv + vec2( 0.0,        -oneTexel.y)).rgb);
    float lBR = luminance(texture(DiffuseSampler, uv + vec2( oneTexel.x, -oneTexel.y)).rgb);

    // Standard Sobel horizontal (Gx) and vertical (Gy) kernels: [-1,0,1; -2,0,2; -1,0,1]
    float gxL = -lTL - 2.0 * lL - lBL + lTR + 2.0 * lR + lBR;
    float gyL = -lTL - 2.0 * lT - lTR + lBL + 2.0 * lB + lBR;
    float edgeLuma = length(vec2(gxL, gyL));

    float dScale = 1.0 / 48.0;
    float dTL = clamp(linearizeDepth(texture(DepthSampler, uv + vec2(-oneTexel.x,  oneTexel.y)).r) * dScale, 0.0, 1.0);
    float dT  = clamp(linearizeDepth(texture(DepthSampler, uv + vec2( 0.0,         oneTexel.y)).r) * dScale, 0.0, 1.0);
    float dTR = clamp(linearizeDepth(texture(DepthSampler, uv + vec2( oneTexel.x,  oneTexel.y)).r) * dScale, 0.0, 1.0);
    float dL  = clamp(linearizeDepth(texture(DepthSampler, uv + vec2(-oneTexel.x,  0.0       )).r) * dScale, 0.0, 1.0);
    float dR  = clamp(linearizeDepth(texture(DepthSampler, uv + vec2( oneTexel.x,  0.0       )).r) * dScale, 0.0, 1.0);
    float dBL = clamp(linearizeDepth(texture(DepthSampler, uv + vec2(-oneTexel.x, -oneTexel.y)).r) * dScale, 0.0, 1.0);
    float dB  = clamp(linearizeDepth(texture(DepthSampler, uv + vec2( 0.0,        -oneTexel.y)).r) * dScale, 0.0, 1.0);
    float dBR = clamp(linearizeDepth(texture(DepthSampler, uv + vec2( oneTexel.x, -oneTexel.y)).r) * dScale, 0.0, 1.0);

    float gxD = -dTL - 2.0 * dL - dBL + dTR + 2.0 * dR + dBR;
    float gyD = -dTL - 2.0 * dT - dTR + dBL + 2.0 * dB + dBR;
    float edgeDepth = length(vec2(gxD, gyD)) * 2.4;

    return clamp(max(edgeLuma * 0.9, edgeDepth), 0.0, 1.0);
}

// Fast stateless 2D hash for animated thermal sensor grain
float hashNoise(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Shared physical thermal intensity model used by both FLIR_WHOT and FLIR_IRON.
// Combines luminance, warm-hue bias (R - B), Beer-Lambert atmospheric falloff, Sobel sharpening,
// subtle scanlines, sensor noise, and lens vignetting.
float computeThermal(vec3 color, float linearDepth, bool isSky) {
    float luma = luminance(color);
    float warmth = max(color.r - color.b, 0.0);
    float edge = computeSobel(texCoord);

    // Deep sky radiates cold thermal background
    float thermal = 0.05;
    if (!isSky) {
        float atmospheric = exp(-linearDepth * 0.011);
        float baseHeat = clamp(luma * 0.72 + warmth * 0.45 + 0.12, 0.0, 1.0);
        thermal = mix(0.14, baseHeat, atmospheric);
        thermal = clamp(thermal + edge * 0.22, 0.0, 1.0);
    }

    thermal = smoothstep(0.05, 0.92, thermal);

    float scanline = 0.97 + 0.03 * sin(texCoord.y * OutSize.y * 1.5);
    float noise = (hashNoise(texCoord * OutSize + fract(Time) * 100.0) - 0.5) * 0.035;
    vec2 centered = texCoord - 0.5;
    float vignette = 1.0 - dot(centered, centered) * 0.85;

    return clamp((thermal + noise) * scanline * vignette, 0.0, 1.0);
}

// 5-stop piecewise-linear FLIR Ironbow false-color LUT (navy -> violet -> crimson -> orange -> white-hot)
vec3 ironbowPalette(float t) {
    vec3 c0 = vec3(0.02, 0.01, 0.12);
    vec3 c1 = vec3(0.36, 0.04, 0.48);
    vec3 c2 = vec3(0.82, 0.16, 0.24);
    vec3 c3 = vec3(0.99, 0.62, 0.06);
    vec3 c4 = vec3(1.00, 0.99, 0.88);

    if (t < 0.25) return mix(c0, c1, t * 4.0);
    if (t < 0.50) return mix(c1, c2, (t - 0.25) * 4.0);
    if (t < 0.75) return mix(c2, c3, (t - 0.50) * 4.0);
    return mix(c3, c4, (t - 0.75) * 4.0);
}

// Outer optical frame brackets placed outside the 2D artificial horizon pitch ladder to avoid overlap
float drawCornerBrackets(vec2 uv) {
    vec2 px = (uv - 0.5) * OutSize;
    float ax = abs(px.x);
    float ay = abs(px.y);

    float bx = step(140.0, ax) * step(ax, 162.0) * step(86.0, ay) * step(ay, 88.0);
    float by = step(66.0, ay) * step(ay, 88.0) * step(160.0, ax) * step(ax, 162.0);
    return clamp(bx + by, 0.0, 1.0);
}

void main() {
    vec3 color = texture(DiffuseSampler, texCoord).rgb;

    // Pass-through safety guard in case mode 0 is ever bound directly
    if (VisionMode < 0.5) {
        fragColor = vec4(color, 1.0);
        return;
    }

    float rawDepth = texture(DepthSampler, texCoord).r;
    float linearDepth = linearizeDepth(rawDepth);
    bool isSky = rawDepth >= 0.9998;

    // --- MODE 1: FLIR WHITE-HOT ---
    if (VisionMode < 1.5) {
        float intensity = computeThermal(color, linearDepth, isSky);
        vec3 flirColor = vec3(intensity * 0.95, intensity * 0.99, intensity);

        // Adaptive bracket contrast so markers remain legible over both hot and cold backgrounds
        float brackets = drawCornerBrackets(texCoord);
        vec3 bracketColor = intensity > 0.55 ? vec3(0.05, 0.08, 0.10) : vec3(0.0, 0.90, 1.0);
        flirColor = mix(flirColor, bracketColor, brackets * 0.75);

        fragColor = vec4(flirColor, 1.0);
        return;
    }

    // --- MODE 2: FLIR IRONBOW (FALSE-COLOR THERMAL) ---
    if (VisionMode < 2.5) {
        float intensity = computeThermal(color, linearDepth, isSky);
        vec3 ironColor = ironbowPalette(intensity);

        float brackets = drawCornerBrackets(texCoord);
        ironColor = mix(ironColor, vec3(0.85, 0.98, 1.0), brackets * 0.7);

        fragColor = vec4(ironColor, 1.0);
        return;
    }

    // --- MODE 3: LINEARIZED DEPTH BUFFER ---
    if (VisionMode < 3.5) {
        // Maps 0..80 blocks linearly, then applies mild gamma curve (1.35) for clearer near-field contrast
        float vis = isSky ? 0.0 : clamp(1.0 - (linearDepth / 80.0), 0.0, 1.0);
        vis = pow(vis, 1.35);
        vec3 depthColor = mix(vec3(0.03, 0.05, 0.12), vec3(0.85, 0.98, 1.0), vis);
        fragColor = vec4(depthColor, 1.0);
        return;
    }

    // --- MODE 4: SOBEL EDGE DETECTION / LIDAR ---
    float edge = computeSobel(texCoord);
    float depthFade = isSky ? 0.0 : exp(-linearDepth * 0.015);
    vec3 baseDark = vec3(luminance(color) * 0.12) * depthFade;
    vec3 edgeGlow = vec3(0.0, 0.88, 1.0) * smoothstep(0.12, 0.65, edge);
    float brackets = drawCornerBrackets(texCoord);

    vec3 sobelColor = baseDark + edgeGlow;
    sobelColor = mix(sobelColor, vec3(1.0, 0.95, 0.85), brackets * 0.7);
    fragColor = vec4(sobelColor, 1.0);
}