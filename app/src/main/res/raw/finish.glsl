// Yakuniy bosqich: aniqlik (ikki masshtabli unsharp mask), kontrast va rang to'yinganligi.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uPx;
uniform float uSharp;     // 0..~2
uniform float uGate;      // shu qiymatdan kichik farqlar kuchaytirilmaydi (qolgan shovqin)
uniform float uContrast;  // -0.5..1
uniform float uSat;       // 1 = o'zgarishsiz
uniform sampler2D uOrig;  // filtrlanmagan (faqat yoritilgan) kadr
uniform float uGrain;     // asl mayda yorqinlik to'qimasining qaytariladigan ulushi (tabiiy ko'rinish uchun)
uniform sampler2D uAi;    // neyron tarmoq natijasi
uniform float uAiMix;     // uning ulushi (0 = ishlatilmaydi)

const vec3 W = vec3(0.299, 0.587, 0.114);

void main() {
    vec3 base = texture2D(uTex, vUv).rgb;
    vec3 c = base;
    if (uAiMix > 0.001) {
        c = mix(base, texture2D(uAi, vUv).rgb, uAiMix);
    }
    if (uSharp > 0.001) {
        vec2 a = uPx;
        vec3 n1 = texture2D(uTex, vUv + vec2(a.x, 0.0)).rgb + texture2D(uTex, vUv - vec2(a.x, 0.0)).rgb
                + texture2D(uTex, vUv + vec2(0.0, a.y)).rgb + texture2D(uTex, vUv - vec2(0.0, a.y)).rgb;
        vec3 n2 = texture2D(uTex, vUv + a).rgb + texture2D(uTex, vUv - a).rgb
                + texture2D(uTex, vUv + vec2(a.x, -a.y)).rgb + texture2D(uTex, vUv + vec2(-a.x, a.y)).rgb;
        vec3 fine = (base * 4.0 + n1 * 2.0 + n2) / 16.0;
        vec2 b = uPx * 2.5;
        vec3 wide = (texture2D(uTex, vUv + vec2(b.x, 0.0)).rgb + texture2D(uTex, vUv - vec2(b.x, 0.0)).rgb
                + texture2D(uTex, vUv + vec2(0.0, b.y)).rgb + texture2D(uTex, vUv - vec2(0.0, b.y)).rgb
                + texture2D(uTex, vUv + b * 0.7).rgb + texture2D(uTex, vUv - b * 0.7).rgb
                + texture2D(uTex, vUv + vec2(b.x, -b.y) * 0.7).rgb + texture2D(uTex, vUv + vec2(-b.x, b.y) * 0.7).rgb
                + fine * 2.0) / 10.0;
        float y = dot(base, W);
        float d = 1.3 * (y - dot(fine, W)) + 0.9 * (y - dot(wide, W));
        // juda mayda farqlar (qolgan shovqin) kuchaytirilmaydi, katta farqlarda halo cheklanadi
        d *= smoothstep(uGate, uGate * 4.0, abs(d));
        d = clamp(d * uSharp, -0.08, 0.08);
        c += vec3(d);
    }
    if (uGrain > 0.001) {
        // haddan tashqari silliq, "chizilgan" ko'rinish bo'lmasligi uchun asl yorqinlik to'qimasidan ozgina qaytariladi
        float g = dot(texture2D(uOrig, vUv).rgb, W) - dot(base, W);
        c += vec3(clamp(g, -0.06, 0.06) * uGrain);
    }
    c = clamp(c, 0.0, 1.0);
    vec3 s = c * c * (3.0 - 2.0 * c);
    c += (s - c) * uContrast;
    float y2 = dot(c, W);
    c = vec3(y2) + (c - vec3(y2)) * uSat;
    gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
