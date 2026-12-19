#version 150

// S_WAVE: the bend of the columns is an S-shaped wave (like the original). Remove this line to get the old thin vertical stripes back.
#define S_WAVE

// Distortion of the original, as seen on the screenshots of the game:
//  1. the picture is bent: wavy columns (trees), big blocks (slabs) that are pushed aside with hard edges, a slow bend of the whole picture
//  2. the bent picture lies over the normal one (a ghost: the sign "PARK" twice)
//  3. the picture is brighter and much harder: bright parts burn out to white (no colour split: the channels are NOT moved apart)
uniform sampler2D Sampler0;   // copy of the frame
uniform sampler2D Sampler1;   // noise (RG)
uniform vec2 ScreenSize;
uniform vec4 Params;          // x = time (s), y = seed of this flash, z = test mode, w = how strong the bent copy lies over the picture (0..1)
uniform vec4 Gain;            // rgb = brightness of the picture, w = contrast
uniform vec4 Ramp;            // x = how much the white blocks burn out (grows when he comes near), y = nearness
uniform vec4 Warp;            // x = wavy columns, y = slabs, z = slow bend (all in screen widths), w = soft edge of the rectangle (0..0.5)

in vec2 localUv;

out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void main() {
    if (Params.z > 0.5) { fragColor = vec4(1.0, 0.0, 0.0, 0.40); return; }

    float edge = min(min(localUv.x, 1.0 - localUv.x), min(localUv.y, 1.0 - localUv.y));
    float soft = smoothstep(0.0, max(Warp.w, 0.0001), edge);
    if (soft <= 0.002) discard;

    float t = Params.x;
    float seed = Params.y;

    // 1a. the slow bend of the original formula (two noises that run against each other)
    vec2 n1 = texture(Sampler1, localUv * vec2(3.0, 2.0) + vec2(t * 0.05, t * 2.0) + seed).rg;
    vec2 n2 = texture(Sampler1, localUv * vec2(3.0, 2.0) - vec2(t, t * 0.05)).rg;
    vec2 bend = (n1 + n2 - 1.0) * Warp.z;

    // 1b. S-shaped bend (NEW): the sideways push is a smooth wave of the HEIGHT (one S over the picture), so a vertical line (a trunk, a
    //     door frame) becomes a letter S. It changes slowly with x and with time, and is stronger in some places than in others.
#ifdef S_WAVE
    float amp = 0.45 + 0.9 * texture(Sampler1, vec2(localUv.x * 1.5 + seed * 1.7, t * 0.15)).r;
    float ph1 = 6.2831853 * (localUv.y * 1.05 + localUv.x * 0.30) + t * 1.1 + seed * 6.0;
    float ph2 = 6.2831853 * (localUv.y * 2.10 - localUv.x * 0.20) - t * 0.8 + seed * 2.0;
    vec2 columns = vec2((sin(ph1) + 0.35 * sin(ph2)) * amp * Warp.x * 0.75, 0.10 * sin(ph1 * 0.5 + 1.0) * Warp.x);
#else
    float wave = texture(Sampler1, vec2(localUv.x * 11.0 + seed * 3.1, localUv.y * 0.6 + t * 1.3)).r - 0.5;
    float wave2 = texture(Sampler1, vec2(localUv.x * 17.0 - seed, localUv.y * 0.3 - t * 0.9)).g - 0.5;
    vec2 columns = vec2((wave + 0.5 * wave2) * Warp.x, 0.35 * wave2 * Warp.x);
#endif

    // 1c. slabs: tall strips of the picture are pushed (up/down more than sideways). The edges are soft: no hard squares ("pixels")
    vec2 sc = vec2(localUv.x * 13.0, localUv.y * 2.4);
    vec2 cell = floor(sc);
    vec2 f = fract(sc);
    float r1 = hash(cell + seed);
    float r2 = hash(cell * 1.7 + seed + 4.0);
    float edgeW = smoothstep(0.0, 0.18, f.x) * smoothstep(1.0, 0.82, f.x) * smoothstep(0.0, 0.10, f.y) * smoothstep(1.0, 0.90, f.y);
    float slabOn = step(0.58, r1) * edgeW;   // the pushed strips are there far away too
    vec2 slab = slabOn * vec2((r2 - 0.5) * 0.6, (r1 - 0.79)) * Warp.y;

    vec2 uv = clamp(gl_FragCoord.xy / ScreenSize + bend + columns + slab, vec2(0.001), vec2(0.999));
    vec3 c = texture(Sampler0, uv).rgb * Gain.rgb;

    // the burn-out of the old white blocks
    // (the grading of the burnt strips is now over the WHOLE film, so there are no light strips any more: the film is one even colour)
    c *= 1.0 + 0.9 * Ramp.x;

    // 3. harder picture: dark stays dark, light burns out
    c = clamp((c - 0.30) * Gain.w + 0.30, 0.0, 1.0);

    fragColor = vec4(c, Params.w * soft);
}
