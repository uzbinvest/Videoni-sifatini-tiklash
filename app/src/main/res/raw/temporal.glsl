// Vaqt bo'yicha jamlash: joriy (shovqinli) kadr oldingi kadrlar yig'indisi bilan o'rtachalanadi.
// Oldingi natija kameraning umumiy siljishiga (uShift) moslab olinadi; mos kelmagan joylarda jamlash qaytadan boshlanadi.
// Alfa kanalida shu pikselda nechta kadr jamlangani saqlanadi (n / 8).
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uTex;    // joriy kadr
uniform sampler2D uPrev;   // jamlangan tarix
uniform vec2 uPx;
uniform vec2 uShift;       // tarixdagi mos nuqta: vUv + uShift
uniform float uThresh;     // shu farqdan boshlab "harakat" deb hisoblanadi
uniform float uMaxN;       // eng ko'pi bilan nechta kadr jamlanadi (0 = o'chirilgan)

const vec3 W = vec3(0.299, 0.587, 0.114);

vec3 area(sampler2D t, vec2 uv) {
    vec2 d = uPx * 2.0;
    vec3 s = texture2D(t, uv).rgb;
    s += texture2D(t, uv + vec2(d.x, 0.0)).rgb + texture2D(t, uv - vec2(d.x, 0.0)).rgb;
    s += texture2D(t, uv + vec2(0.0, d.y)).rgb + texture2D(t, uv - vec2(0.0, d.y)).rgb;
    s += texture2D(t, uv + d).rgb + texture2D(t, uv - d).rgb;
    s += texture2D(t, uv + vec2(d.x, -d.y)).rgb + texture2D(t, uv + vec2(-d.x, d.y)).rgb;
    return s / 9.0;
}

// Catmull-Rom interpolyatsiyasi: siljitilgan tarix har kadrda xiralashib ketmasligi uchun
vec3 sharpSample(sampler2D t, vec2 uv) {
    vec2 size = 1.0 / uPx;
    vec2 pos = uv * size;
    vec2 tc1 = floor(pos - 0.5) + 0.5;
    vec2 f = pos - tc1;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2;
    vec2 o12 = w2 / w12;
    vec2 t0 = (tc1 - 1.0) * uPx;
    vec2 t3 = (tc1 + 2.0) * uPx;
    vec2 t12 = (tc1 + o12) * uPx;
    vec3 r = texture2D(t, vec2(t0.x, t0.y)).rgb * (w0.x * w0.y);
    r += texture2D(t, vec2(t12.x, t0.y)).rgb * (w12.x * w0.y);
    r += texture2D(t, vec2(t3.x, t0.y)).rgb * (w3.x * w0.y);
    r += texture2D(t, vec2(t0.x, t12.y)).rgb * (w0.x * w12.y);
    r += texture2D(t, vec2(t12.x, t12.y)).rgb * (w12.x * w12.y);
    r += texture2D(t, vec2(t3.x, t12.y)).rgb * (w3.x * w12.y);
    r += texture2D(t, vec2(t0.x, t3.y)).rgb * (w0.x * w3.y);
    r += texture2D(t, vec2(t12.x, t3.y)).rgb * (w12.x * w3.y);
    r += texture2D(t, vec2(t3.x, t3.y)).rgb * (w3.x * w3.y);
    return clamp(r, 0.0, 1.0);
}

void main() {
    vec3 c = texture2D(uTex, vUv).rgb;
    vec2 puv = vUv + uShift;
    vec2 edge = uPx * 3.0;
    float inside = step(edge.x, puv.x) * step(puv.x, 1.0 - edge.x) * step(edge.y, puv.y) * step(puv.y, 1.0 - edge.y);
    vec3 h = sharpSample(uPrev, puv);
    float n = texture2D(uPrev, puv).a * 8.0;
    vec3 dl = area(uTex, vUv) - area(uPrev, puv);   // hudud bo'yicha farq: haqiqiy harakat
    vec3 dp = c - h;                                // piksel farqi: asosan shovqin
    float dRegion = abs(dot(dl, W)) + 0.5 * max(abs(dl.r - dl.g), abs(dl.b - dl.g));
    float d = max(dRegion, 0.22 * abs(dot(dp, W)));
    float valid = (1.0 - smoothstep(uThresh, uThresh * 2.0, d)) * inside * step(0.5, uMaxN);
    float nNew = min(n * valid + 1.0, max(uMaxN, 1.0));
    float k = valid * (nNew - 1.0) / nNew;
    gl_FragColor = vec4(mix(c, h, k), nNew / 8.0);
}
