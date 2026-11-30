// Vaqt bo'yicha shovqin kamaytirish: harakat yo'q joylarda oldingi (tozalangan) kadr bilan aralashtiriladi.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uTex;    // joriy kadr
uniform sampler2D uPrev;   // oldingi natija
uniform vec2 uPx;
uniform float uBlend;      // oldingi kadrning eng katta ulushi (0 = o'chirilgan)
uniform float uThresh;     // harakat deb hisoblanadigan farq

vec3 soft(sampler2D t, vec2 uv) {
    vec2 d = uPx * 2.0;
    return (texture2D(t, uv).rgb * 2.0
            + texture2D(t, uv + vec2(d.x, 0.0)).rgb + texture2D(t, uv - vec2(d.x, 0.0)).rgb
            + texture2D(t, uv + vec2(0.0, d.y)).rgb + texture2D(t, uv - vec2(0.0, d.y)).rgb) / 6.0;
}

void main() {
    vec3 c = texture2D(uTex, vUv).rgb;
    vec3 p = texture2D(uPrev, vUv).rgb;
    vec3 dl = abs(soft(uTex, vUv) - soft(uPrev, vUv));   // hudud bo'yicha farq - haqiqiy harakat
    vec3 dp = abs(c - p);                                // piksel farqi - shovqin yoki mayda harakat
    float d = max(2.50 * max(dl.r, max(dl.g, dl.b)), 0.45 * max(dp.r, max(dp.g, dp.b)));
    float k = uBlend * (1.0 - smoothstep(uThresh, uThresh * 2.5, d));
    gl_FragColor = vec4(mix(c, p, k), 1.0);
}
