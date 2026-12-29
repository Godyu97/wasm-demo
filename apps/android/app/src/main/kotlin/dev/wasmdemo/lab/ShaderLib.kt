package dev.wasmdemo.lab

import android.opengl.GLES20.*

internal class Shader(vert: String, frag: String, attribs: List<String>, uniforms: List<String>) {
    val program = compileProgram(vert, frag, attribs)
    private val locs = HashMap<String, Int>(uniforms.size * 2).apply {
        for (u in uniforms) put(u, glGetUniformLocation(program, u))
    }
    fun use() = glUseProgram(program)
    fun u(name: String): Int = locs[name] ?: -1
    fun dispose() = glDeleteProgram(program)
}

private const val ACES_GLSL = """
vec3 aces(vec3 x){
    return clamp((x*(2.51*x+0.03))/(x*(2.43*x+0.59)+0.14),0.0,1.0);
}
vec3 toSrgb(vec3 c){
    return pow(max(c,0.0),vec3(0.4545));
}
"""

private const val INST_VERT_HEADER = """
attribute vec3 aPos;
attribute vec3 aNorm;
attribute vec2 aUv;
attribute vec3 aCol;
attribute vec4 iC0;
attribute vec4 iC1;
attribute vec4 iC2;
attribute vec4 iC3;
"""

private const val INST_TRANSFORM = """
vec3 worldPos = iC0.xyz * aPos.x + iC1.xyz * aPos.y + iC2.xyz * aPos.z + iC3.xyz;
vec3 c0 = cross(iC1.xyz, iC2.xyz);
vec3 c1 = cross(iC2.xyz, iC0.xyz);
vec3 c2 = cross(iC0.xyz, iC1.xyz);
vec3 worldNorm = normalize(c0 * aNorm.x + c1 * aNorm.y + c2 * aNorm.z + vec3(0.0, 0.00001, 0.0));
vec3 instTint = vec3(iC0.w, iC1.w, iC2.w);
float instAlpha = iC3.w;
"""

internal class ShaderLib {
    // 1. Main PBR-inspired lit shader (hemisphere + key + rim + clearcoat + specular + fog + ACES)
    val lit = Shader(
        vert = """
            precision highp float;
            $INST_VERT_HEADER
            uniform mat4 uVP;
            uniform float uUvScale;
            varying vec3 vPos;
            varying vec3 vNorm;
            varying vec2 vUv;
            varying vec3 vCol;
            varying float vAlpha;
            void main(){
                $INST_TRANSFORM
                gl_Position = uVP * vec4(worldPos, 1.0);
                vPos = worldPos;
                vNorm = worldNorm;
                vUv = aUv * uUvScale;
                vCol = aCol * instTint;
                vAlpha = instAlpha;
            }
        """,
        frag = """
            precision highp float;
            varying vec3 vPos;
            varying vec3 vNorm;
            varying vec2 vUv;
            varying vec3 vCol;
            varying float vAlpha;
            uniform sampler2D uTex;
            uniform sampler2D uNormal;
            uniform float uHasNormal;
            uniform float uNormalScale;
            uniform vec3 uEye;
            uniform vec3 uKeyDir;
            uniform vec3 uKeyCol;
            uniform vec3 uRimDir;
            uniform vec3 uRimCol;
            uniform vec3 uHemiSky;
            uniform vec3 uHemiGround;
            uniform vec4 uFog;
            uniform vec4 uMat;
            uniform float uAlphaTest;
            uniform float uTone;
            $ACES_GLSL
            void main(){
                vec4 texel = texture2D(uTex, vUv);
                if (uAlphaTest > 0.0 && texel.a < uAlphaTest) discard;
                vec3 base = pow(max(texel.rgb * vCol, 0.0001), vec3(2.2));
                vec3 N = normalize(vNorm);
                if (uHasNormal > 0.5) {
                    vec3 nm = texture2D(uNormal, vUv).xyz * 2.0 - 1.0;
                    vec3 T = normalize(cross(abs(N.y) > 0.9 ? vec3(1.0,0.0,0.0) : vec3(0.0,1.0,0.0), N));
                    vec3 B = cross(N, T);
                    N = normalize(N + (T * nm.x + B * nm.y) * uNormalScale);
                }
                vec3 V = normalize(uEye - vPos);
                if (!gl_FrontFacing) N = -N;
                float rough = clamp(uMat.x, 0.06, 1.0);
                float metal = clamp(uMat.y, 0.0, 1.0);
                float coat = uMat.z;
                float emis = uMat.w;

                vec3 hemi = mix(uHemiGround, uHemiSky, N.y * 0.5 + 0.5);
                vec3 L = normalize(uKeyDir);
                vec3 H = normalize(L + V);
                float NdotL = max(dot(N, L), 0.0);
                float NdotV = max(dot(N, V), 0.001);
                float NdotH = max(dot(N, H), 0.0);

                float shininess = mix(128.0, 6.0, rough * rough);
                float specPow = pow(NdotH, shininess) * (1.0 - rough * 0.78);
                vec3 f0 = mix(vec3(0.04), base, metal);
                float fres = pow(1.0 - NdotV, 4.0);
                vec3 F = f0 + (1.0 - f0) * fres;

                vec3 L2 = normalize(uRimDir);
                vec3 H2 = normalize(L2 + V);
                float NdotL2 = max(dot(N, L2), 0.0);
                float rimSpec = pow(max(dot(N, H2), 0.0), mix(64.0, 8.0, rough)) * (1.0 - rough * 0.65);

                // Analytic sky/ground reflection lobe for metallic & clearcoat pop
                vec3 col = base * (1.0 - metal * 0.86) * (hemi * 0.62 + uKeyCol * NdotL * 0.88 + uRimCol * NdotL2 * 0.36);
                if (rough < 0.82 || metal > 0.08 || coat > 0.01) {
                    vec3 R = reflect(-V, N);
                    vec3 env = mix(uHemiGround * 0.55, uHemiSky * 1.15, smoothstep(-0.35, 0.72, R.y));
                    env += uKeyCol * pow(max(dot(R, L), 0.0), mix(36.0, 4.0, rough)) * 0.38;
                    env += uRimCol * pow(max(dot(R, L2), 0.0), mix(24.0, 4.0, rough)) * 0.24;
                    col += (uKeyCol * specPow * 0.82 + uRimCol * rimSpec * 0.38) * mix(vec3(0.45), base * 1.15 + 0.18, metal);
                    col += env * (F * (1.0 - rough * 0.72) * (0.16 + metal * 0.82));
                    if (coat > 0.01) {
                        float coatSpec = pow(NdotH, 180.0) * 1.35 + pow(max(dot(N, H2), 0.0), 96.0) * 0.45;
                        float coatFres = pow(1.0 - NdotV, 4.5);
                        col += (uKeyCol * coatSpec + env * coatFres * 0.42) * coat;
                    }
                }
                col += base * emis;

                float dist = length(vPos - uEye);
                float haze = 1.0 - exp(-uFog.w * uFog.w * dist * dist);
                vec3 fogLin = pow(max(uFog.rgb, 0.0001), vec3(2.2));
                col = mix(col, fogLin, clamp(haze, 0.0, 1.0) * step(0.00001, uFog.w));
                if (uTone > 0.5) col = toSrgb(aces(col));
                gl_FragColor = vec4(col, vAlpha * texel.a);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol", "iC0", "iC1", "iC2", "iC3"),
        uniforms = listOf("uVP", "uUvScale", "uTex", "uNormal", "uHasNormal", "uNormalScale", "uEye",
            "uKeyDir", "uKeyCol", "uRimDir", "uRimCol", "uHemiSky", "uHemiGround", "uFog", "uMat", "uAlphaTest", "uTone"),
    )

    // 2. Unlit emissive / additive / sprite / line shader
    val unlit = Shader(
        vert = """
            precision highp float;
            $INST_VERT_HEADER
            uniform mat4 uVP;
            varying vec2 vUv;
            varying vec3 vCol;
            varying float vAlpha;
            varying vec3 vPos;
            void main(){
                $INST_TRANSFORM
                gl_Position = uVP * vec4(worldPos, 1.0);
                vUv = aUv;
                vCol = aCol * instTint;
                vAlpha = instAlpha;
                vPos = worldPos;
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vUv;
            varying vec3 vCol;
            varying float vAlpha;
            varying vec3 vPos;
            uniform sampler2D uTex;
            uniform vec3 uEye;
            uniform vec3 uGain;
            uniform vec4 uFog;
            uniform float uTone;
            $ACES_GLSL
            void main(){
                vec4 texel = texture2D(uTex, vUv);
                vec3 c = texel.rgb * vCol * uGain;
                float a = texel.a * vAlpha;
                if (uFog.w > 0.00001) {
                    float vDist = length(vPos - uEye);
                    float haze = 1.0 - exp(-uFog.w * uFog.w * vDist * vDist);
                    c = mix(c, uFog.rgb, clamp(haze, 0.0, 1.0));
                }
                if (uTone > 0.5) c = toSrgb(aces(pow(max(c, 0.0001), vec3(1.6))));
                gl_FragColor = vec4(c, a);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol", "iC0", "iC1", "iC2", "iC3"),
        uniforms = listOf("uVP", "uEye", "uTex", "uGain", "uFog", "uTone"),
    )

    // 3. Sky dome + ocean shader matching Web's horizon.ts + Arena twilight sky
    val sky = Shader(
        vert = """
            precision highp float;
            attribute vec3 aPos;
            uniform mat4 uVP;
            uniform vec3 uCenter;
            uniform float uScale;
            varying vec3 vDir;
            varying vec3 vWorld;
            void main(){
                vec3 p = uCenter + aPos * uScale;
                vWorld = p;
                vDir = aPos;
                gl_Position = uVP * vec4(p, 1.0);
            }
        """,
        frag = """
            precision highp float;
            varying vec3 vDir;
            varying vec3 vWorld;
            uniform sampler2D uTex;
            uniform sampler2D uNoise;
            uniform vec3 uSun;
            uniform vec3 uEye;
            uniform float uTime;
            uniform float uMode;
            $ACES_GLSL
            float n(vec2 p){ return texture2D(uNoise, p * 0.00390625).r; }
            float fbm(vec2 p){
                mat2 m = mat2(1.86, -0.84, 0.84, 1.86);
                return n(p)*0.5 + n(m*p)*0.25 + n(m*m*p)*0.14 + n(m*m*m*p)*0.07 + n(m*m*m*m*p)*0.04;
            }
            void main(){
                vec3 d = normalize(vDir);
                vec3 c = vec3(0.0);
                if (uMode < 0.5) {
                    // 0: Pacific Coast warm coral sunset (Web sunset) with fast 3-octave mountain ridges
                    float h = max(0.0, d.y);
                    float r = distance(uSun, d);
                    float glow = exp(-r * 3.4);
                    float az = atan(d.x, -d.z) - atan(uSun.x, -uSun.z);
                    vec2 uv = vec2(fract(0.607 + az * 0.159155), clamp(0.5 - asin(clamp(h, 0.0, 1.0)) * 0.31831, 0.01, 0.99));
                    vec3 photo = texture2D(uTex, uv).rgb;
                    float light = dot(photo, vec3(0.56, 0.33, 0.11));
                    c = mix(vec3(0.045, 0.025, 0.15), vec3(0.56, 0.14, 0.24), smoothstep(0.14, 0.62, light));
                    c = mix(c, vec3(1.58, 0.42, 0.15), smoothstep(0.52, 0.94, light));
                    c += vec3(0.012, 0.025, 0.18) * photo.b + vec3(1.05, 0.26, 0.05) * glow + vec3(1.15, 0.46, 0.10) * exp(-h * 18.0);
                    c *= 1.0 - 0.65 * smoothstep(0.22, 0.72, h);
                    c += vec3(1.8, 0.76, 0.22) * exp(-r * 15.0) + vec3(6.0, 5.0, 2.0) * (1.0 - smoothstep(0.048, 0.052, r));
                    vec2 dxz = normalize(d.xz + vec2(0.0001, 0.0));
                    for (int layer = 0; layer < 3; layer++) {
                        float k = float(layer);
                        vec2 mp = dxz * (10.0 + 3.0 * k) + vec2(25.0 * k, 31.0);
                        float ridge = n(mp) * 0.58 + n(mp * 2.13 + vec2(7.0, 3.0)) * 0.28 + n(mp * 4.41) * 0.14;
                        float y = (ridge - 0.37) * (0.42 - k * 0.065) + 0.032 - 0.017 * k;
                        y *= smoothstep(0.09, 0.45, r) * 0.86 + 0.14;
                        vec3 mt = mix(vec3(0.46, 0.12, 0.19), vec3(0.055, 0.028, 0.12), k * 0.49) + glow * vec3(0.48, 0.14, 0.045);
                        c = mix(c, mt, 1.0 - smoothstep(y - 0.002, y + 0.001, d.y));
                    }
                    if (d.y < 0.0) {
                        c = mix(vec3(0.42, 0.11, 0.18), vec3(0.02, 0.035, 0.11), smoothstep(0.0, 0.22, -d.y));
                    }
                } else if (uMode < 1.5) {
                    // 1: Neo-Kowloon moody haze + magenta horizon (Web city)
                    float haze = fbm(d.xz * vec2(4.0, 9.0) / (abs(d.y) + 0.27) + uTime * 0.009);
                    c = mix(vec3(0.006, 0.012, 0.051), vec3(0.08, 0.105, 0.34), haze * exp(-abs(d.y) * 2.0));
                    c += vec3(0.47, 0.026, 0.12) * pow(max(1.0 - abs(d.y), 0.0), 10.0);
                } else if (uMode < 2.5) {
                    // 2: Orbital Spire nebula + stars + 3D lit Moon (Web orbit)
                    float h = abs(d.y);
                    vec2 p = d.xy + vec2(1.6, -0.49) * d.z;
                    float dust = fbm(p * 4.0 + fbm(p * 14.0) * 0.49);
                    float veil = pow(max(1.0 - abs(dot(d, normalize(vec3(0.34, 1.0, 0.2)))), 0.0), 6.0);
                    c = vec3(0.009, 0.011, 0.052) + vec3(0.23, 0.041, 0.41) * dust * dust * (veil * 3.0 + 0.3);
                    vec2 star = p * 260.0;
                    c += smoothstep(0.968, 1.0, n(floor(star) + 0.5)) * (1.0 - smoothstep(0.0, 0.42, length(fract(star) - 0.5))) * 1.45;
                    vec3 axis = normalize(vec3(-0.54, 0.195, -1.0));
                    vec3 right = normalize(cross(axis, vec3(0.0, 1.0, 0.0)));
                    vec2 xy = vec2(dot(d, right), dot(d, cross(right, axis))) / 0.244;
                    float r = length(xy);
                    if (dot(d, axis) > 0.0) {
                        c += vec3(0.21, 0.4, 1.3) * exp(-abs(r - 1.0) * 8.0);
                        if (r < 1.0) {
                            vec3 normal = vec3(xy, sqrt(max(1.0 - r * r, 0.0)));
                            vec2 uv = vec2(0.5 + atan(normal.x, normal.z) * 0.159155, 0.5 - asin(clamp(normal.y, -1.0, 1.0)) * 0.31831);
                            vec3 albedo = texture2D(uTex, uv).rgb;
                            float key = max(0.0, dot(normal, normalize(vec3(0.87, 0.51, 0.02))));
                            vec3 surf = vec3(0.023, 0.027, 0.105) + albedo * vec3(0.46, 0.38, 0.8);
                            surf += albedo * vec3(2.5, 3.3, 5.0) * key;
                            surf += vec3(0.32, 0.65, 1.6) * pow(1.0 - normal.z, 3.0) * (0.22 + key);
                            c = mix(surf, c, smoothstep(0.99, 1.0, r));
                        }
                    }
                    c += vec3(0.035, 0.28, 0.69) * exp(-h * 9.0);
                } else if (uMode < 3.5) {
                    // 3: Pacific ocean animated plane (Web sea)
                    vec3 wd = normalize(vWorld - uEye);
                    vec2 p = vWorld.xz * vec2(0.085, 0.83);
                    float wave = n(p + uTime * 0.38) * 0.54 + n(p * 2.17 - uTime * 0.31) * 0.3 + n(p * 5.4 + uTime * 0.6) * 0.16;
                    c = mix(vec3(0.019, 0.036, 0.12), vec3(0.39, 0.077, 0.2), 1.0 - smoothstep(0.0, 0.19, -wd.y + wave * 0.04));
                    c *= wave + 0.58;
                    float r = length(normalize(wd.xz + vec2(0.0001)) - normalize(uSun.xz));
                    float shine = max(0.0, 1.0 - r * 3.7);
                    c += vec3(1.29, 0.34, 0.07) * pow(shine, 3.0) * (0.2 + smoothstep(0.35, 0.69, wave) * 2.0);
                    c += vec3(2.0, 1.3, 0.55) * smoothstep(0.46, 0.65, wave) * (1.0 - smoothstep(0.0, 0.085, r));
                } else if (uMode > 4.5) {
                    // 5..8: world panoramas, 9..12: their river reflections.
                    float tile = mod(uMode - 5.0, 4.0);
                    bool water = uMode > 8.5;
                    float wave = 0.5;
                    if (water) {
                        d = normalize(vWorld - uEye);
                        wave = n(vWorld.xz * vec2(0.055,0.4) + uTime*0.29);
                        d.y = -d.y + (wave - 0.5)*0.1;
                    }
                    float angle = atan(d.x, -d.z) + 0.22;
                    vec2 uv = vec2(0.5 + angle*0.49, 0.782 - asin(clamp(d.y,-1.0,1.0))*1.34);
                    vec2 offset = vec2(mod(tile,2.0), floor(tile*0.5));
                    vec3 photo = texture2D(uTex, 0.5*(offset + clamp(uv,0.014,0.986))).rgb;
                    vec3 mist = tile < 0.5 ? vec3(0.72,0.51,0.64) :
                        tile < 1.5 ? vec3(0.51,0.80,0.76) :
                        tile < 2.5 ? vec3(0.18,0.14,0.38) : vec3(0.90,0.47,0.31);
                    float haze = fbm(d.xz*5.0/(abs(d.y)+0.35)+uTime*0.007);
                    vec3 sky = mix(mist,vec3(0.12,0.19,0.36),smoothstep(0.02,0.55,d.y+haze*0.15));
                    float ridge = (fbm(normalize(d.xz + 0.0001)*11.0)-0.32)*0.41;
                    sky *= 0.42 + 0.58*smoothstep(ridge-0.002, ridge+0.002, d.y);
                    float weight = (1.0-smoothstep(0.64,1.0,abs(angle)))*smoothstep(0.02,0.18,uv.y);
                    c = mix(sky,photo,weight);
                    if (water) c *= 0.63 + 0.32*wave;
                    gl_FragColor = vec4(c,1.0);
                    return;
                } else {
                    // 4: Arena twilight panorama with procedural stars, crisp moon, haze & city silhouette texture
                    float u = fract(0.5 + atan(d.x, -d.z) * 0.159155);
                    float v = clamp(0.5 - asin(clamp(d.y, -1.0, 1.0)) * 0.31831 * 2.15 + 0.07, 0.0, 1.0);
                    vec3 tex = texture2D(uTex, vec2(u, v)).rgb;
                    gl_FragColor = vec4(tex, 1.0);
                    return;
                }
                gl_FragColor = vec4(toSrgb(aces(c)), 1.0);
            }
        """,
        attribs = listOf("aPos"),
        uniforms = listOf("uVP", "uCenter", "uScale", "uTex", "uNoise", "uSun", "uEye", "uTime", "uMode"),
    )

    // 4. Asphalt road shader matching Web's asphalt.ts (normal + wear/wet/paint mask + neon reflections + roadLights)
    val asphalt = Shader(
        vert = """
            precision highp float;
            attribute vec3 aPos;
            attribute vec3 aNorm;
            attribute vec2 aUv;
            attribute vec3 aCol;
            uniform mat4 uVP;
            varying vec3 vPos;
            varying vec3 vNorm;
            varying vec2 vUv;
            varying vec3 vTan;
            void main(){
                gl_Position = uVP * vec4(aPos, 1.0);
                vPos = aPos;
                vNorm = aNorm;
                vUv = aUv;
                vTan = aCol;
            }
        """,
        frag = """
            precision highp float;
            varying vec3 vPos;
            varying vec3 vNorm;
            varying vec2 vUv;
            varying vec3 vTan;
            uniform sampler2D uAlbedo;
            uniform sampler2D uNormal;
            uniform sampler2D uMask;
            uniform sampler2D uRoadLights;
            uniform vec3 uEye;
            uniform vec3 uSun;
            uniform vec4 uFog;
            uniform float uRoute;
            uniform float uTier;
            uniform float uOrigin;
            $ACES_GLSL
            void main(){
                vec2 p = vUv;
                vec2 fineUv = vec2(p.x * 4.0, p.y * 6.0);
                vec3 mask = texture2D(uMask, vec2(p.x, fract(p.y))).rgb;
                vec3 albedo = pow(max(texture2D(uAlbedo, fineUv).rgb, 0.001), vec3(2.2));
                albedo *= vec3(0.54, 0.71, 0.99) * mask.r;
                vec3 stripe = p.x < 0.1 ? vec3(1.0, 0.57, 0.04) : vec3(0.85, 0.86, 0.94);
                albedo = mix(albedo, stripe, mask.b);

                vec3 N = normalize(vNorm);
                vec3 T = normalize(vTan);
                vec3 B = cross(N, T);
                vec3 nm = texture2D(uNormal, fineUv).xyz * 2.0 - 1.0;
                N = normalize(N + (T * nm.x + B * nm.y) * 0.52);

                float roughBase = (uRoute > 0.5 && uRoute < 1.5) ? 0.85 : 1.0;
                float roughnessFactor = clamp(roughBase * mask.g, 0.12, 1.0);
                float gloss = pow(1.0 - roughnessFactor, 2.3);

                vec3 V = normalize(uEye - vPos);
                vec3 L = normalize(uSun);
                vec3 H = normalize(L + V);
                float NdotL = max(dot(N, L), 0.0);
                vec3 keyCol = (uRoute < 0.5) ? vec3(1.0, 0.78, 0.62) * 1.28 : (uRoute < 1.5) ? vec3(0.95, 0.42, 0.66) * 0.88 : vec3(0.71, 0.93, 1.0) * 0.95;
                vec3 hemi = mix(vec3(0.24, 0.22, 0.30), (uRoute < 0.5 ? vec3(0.68, 0.60, 0.72) : vec3(0.45, 0.58, 0.88)), 0.76);
                vec3 col = albedo * (hemi * 0.62 + keyCol * NdotL * 0.82);
                col += keyCol * pow(max(dot(N, H), 0.0), mix(112.0, 10.0, roughnessFactor)) * gloss * 0.42;

                float u = p.x + 0.065 * nm.x;
                float along = mod(p.y - uOrigin + 120.0, 120.0) / 3.0;
                if (uTier > 1.5 && along >= 0.0 && along < 1.0) {
                    vec3 lf = texture2D(uRoadLights, vec2(clamp(u, 0.0, 1.0), along)).rgb;
                    col *= 1.0 - lf.g * 0.84;
                    col += vec3(lf.r * 0.34, 0.025 * lf.r, lf.b * 0.58) * gloss * 0.48;
                }
                float breakup = 0.45 + 0.55 * pow(abs(sin(p.y * 4.71 + nm.x * 12.0)), 3.0);
                vec3 left = vec3(0.008, 0.42, 0.78) * exp(-22.0 * abs(u - 0.135));
                vec3 right = (uRoute > 1.5 ? vec3(0.16, 0.24, 0.88) : (uRoute > 0.5 ? vec3(0.58, 0.04, 0.22) : vec3(0.48, 0.10, 0.15))) * exp(-22.0 * abs(u - 0.86));
                col += min(1.0, uTier) * gloss * (left + right) * breakup * 0.58;

                if (uRoute < 0.5) {
                    float streak = dot(normalize(V.xz + vec2(0.0001)), normalize(vec2(-uSun.x, -uSun.z)));
                    col += vec3(0.92, 0.34, 0.18) * pow(max(0.0, streak), 38.0) * pow(1.0 - abs(V.y), 3.2) * gloss * 0.62;
                } else if (uRoute > 1.5) {
                    col += vec3(0.008, 0.13, 0.23) * (0.13 + step(0.98, fract(p.y * 4.0)));
                }

                float dist = length(vPos - uEye);
                float haze = 1.0 - exp(-uFog.w * uFog.w * dist * dist);
                vec3 fogLin = pow(max(uFog.rgb, 0.0001), vec3(2.2));
                col = mix(col, fogLin, clamp(haze, 0.0, 1.0));
                gl_FragColor = vec4(toSrgb(aces(col)), 1.0);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol"),
        uniforms = listOf("uVP", "uAlbedo", "uNormal", "uMask", "uRoadLights", "uEye", "uSun", "uFog", "uRoute", "uTier", "uOrigin"),
    )

    // 5. Skyscraper & Orbital spire position-seeded 4-column facade atlas (Web architecture.ts)
    val facade = Shader(
        vert = """
            precision highp float;
            $INST_VERT_HEADER
            uniform mat4 uVP;
            uniform float uSpire;
            uniform vec3 uEye;
            varying vec2 vUv;
            varying float vDist;
            void main(){
                $INST_TRANSFORM
                vec3 anchor = iC3.xyz;
                float col = mod(abs(floor(anchor.x + anchor.z)), 4.0);
                float h = length(iC1.xyz);
                if (uSpire > 0.5) {
                    vUv = vec2(col * 0.25 + aUv.x * 0.25, aUv.y * h / 60.0 + fract(anchor.y));
                } else {
                    float edge = abs(aNorm.x);
                    vUv = vec2((col + edge * 0.0 + mix(0.012, 0.988, aUv.x)) * 0.25, aUv.y * h / 60.0 + fract(anchor.y));
                }
                gl_Position = uVP * vec4(worldPos, 1.0);
                vDist = length(worldPos - uEye);
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vUv;
            varying float vDist;
            uniform sampler2D uTex;
            uniform vec3 uTint;
            uniform vec4 uFog;
            $ACES_GLSL
            void main(){
                vec3 c = pow(max(texture2D(uTex, vUv).rgb, 0.0001), vec3(2.0)) * uTint;
                float haze = 1.0 - exp(-uFog.w * uFog.w * vDist * vDist);
                vec3 fogLin = pow(max(uFog.rgb, 0.0001), vec3(2.2));
                c = mix(c, fogLin, clamp(haze, 0.0, 1.0));
                gl_FragColor = vec4(toSrgb(aces(c)), 1.0);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol", "iC0", "iC1", "iC2", "iC3"),
        uniforms = listOf("uVP", "uSpire", "uEye", "uTex", "uTint", "uFog"),
    )

    // 6. Wet concrete reflective garage floor (Web garage.ts Reflector shader)
    val garageFloor = Shader(
        vert = """
            precision highp float;
            attribute vec3 aPos;
            attribute vec3 aNorm;
            attribute vec2 aUv;
            attribute vec3 aCol;
            uniform mat4 uVP;
            varying vec2 vSlab;
            varying vec4 vClip;
            varying vec3 vWorld;
            void main(){
                vec4 clip = uVP * vec4(aPos, 1.0);
                gl_Position = clip;
                vClip = clip;
                vWorld = aPos;
                vSlab = aPos.xz / 3.6;
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vSlab;
            varying vec4 vClip;
            varying vec3 vWorld;
            uniform sampler2D uReflect;
            uniform sampler2D uConcrete;
            uniform sampler2D uGrain;
            uniform vec3 uEye;
            uniform float uHasMirror;
            $ACES_GLSL
            void main(){
                float wear = texture2D(uConcrete, vSlab).g;
                vec2 slope = texture2D(uGrain, vSlab).xy - 0.5;
                vec2 screenUv = vClip.xy / vClip.w * 0.5 + 0.5;
                vec2 p = clamp(vec2(screenUv.x, 1.0 - screenUv.y) + slope * vec2(0.035, 0.14), 0.002, 0.998);
                float gloss = clamp(0.64 - wear * 2.15, 0.08, 0.56);
                vec3 mirror = uHasMirror > 0.5 ? pow(max(texture2D(uReflect, p).rgb, 0.0001), vec3(1.95)) : vec3(0.03, 0.05, 0.12);
                vec3 floorCol = vec3(0.055, 0.08, 0.14) * (0.28 + wear * wear * 3.8);
                vec3 col = mirror * gloss * 0.92 + floorCol;
                float dist = length(vWorld - uEye);
                float haze = 1.0 - exp(-0.048 * 0.048 * dist * dist);
                col = mix(col, vec3(0.01, 0.018, 0.05), clamp(haze, 0.0, 1.0));
                gl_FragColor = vec4(toSrgb(aces(col)), 1.0);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol"),
        uniforms = listOf("uVP", "uReflect", "uConcrete", "uGrain", "uEye", "uHasMirror"),
    )

    // 7. View-space billboarded exhaust plasma flame (Web livery.ts exhaustFlame)
    val flame = Shader(
        vert = """
            precision highp float;
            $INST_VERT_HEADER
            uniform mat4 uView;
            uniform mat4 uProj;
            varying vec2 vPlume;
            varying float vPulse;
            void main(){
                vec4 nozzle = uView * vec4(iC3.xyz, 1.0);
                vec4 tip = nozzle + uView * vec4(iC2.xyz, 0.0);
                vec2 axis = tip.xy * nozzle.z - nozzle.xy * tip.z;
                float al = length(axis);
                vec2 across = al > 0.0001 ? vec2(-axis.y, axis.x) / al : vec2(1.0, 0.0);
                float t = aUv.y;
                vec4 eye = mix(nozzle, tip, t);
                eye.xy += across * aPos.x * (0.49 + 0.21 * t);
                gl_Position = uProj * eye;
                vPlume = aUv;
                vPulse = length(iC2.xyz) * 18.0 + iC3.w * 20.0;
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vPlume;
            varying float vPulse;
            void main(){
                float t = vPlume.y;
                float x = vPlume.x * 2.0 - 1.0;
                float wobble = sin(43.0 * t + vPulse) * 0.024 + sin(93.0 * t - vPulse) * 0.013;
                float d = abs(x + wobble * t);
                float flare = 1.0 - smoothstep(0.0, 0.32, t);
                float diamonds = 0.75 + 0.25 * cos(t * 34.0 - vPulse * 0.24);
                float core = 1.0 - smoothstep(0.045, 0.29 * diamonds + 0.07, d / max(0.15, 1.05 - 0.76 * t));
                float halo = exp(-d * d * 6.0);
                vec3 c = mix(vec3(0.01, 0.86, 1.85), vec3(0.24, 0.05, 1.35), smoothstep(0.09, 0.72, t)) * halo;
                c += vec3(1.15, 1.55, 1.75) * core * (flare + 0.72 * diamonds * (1.0 - t));
                c += vec3(0.08, 0.6, 1.5) * flare * exp(-3.0 * d * d);
                float nozzle = 1.0 - smoothstep(0.24, 0.86, d / (0.5 + 0.62 * smoothstep(0.0, 0.2, t)));
                float a = nozzle * (1.0 - smoothstep(0.045, 1.0, t)) * smoothstep(0.0, 0.046, t);
                gl_FragColor = vec4(c * a, a);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol", "iC0", "iC1", "iC2", "iC3"),
        uniforms = listOf("uView", "uProj"),
    )

    // 8. Animated racing line with curvature speed warning (Web line.ts)
    val racingLine = Shader(
        vert = """
            precision highp float;
            attribute vec3 aPos;
            attribute vec3 aNorm;
            attribute vec2 aUv;
            attribute vec3 aCol;
            uniform mat4 uVP;
            varying vec2 vLane;
            varying float vStress;
            void main(){
                vLane = aUv;
                vStress = aCol.r;
                gl_Position = uVP * vec4(aPos, 1.0);
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vLane;
            varying float vStress;
            uniform float uOriginM;
            uniform float uLengthM;
            uniform float uVelocity;
            void main(){
                float d = mod(vLane.y - uOriginM + 4.0 + uLengthM, uLengthM) - 4.0;
                if (d < 2.0 || d > 118.0) discard;
                float warning = smoothstep(29.0, 57.0, vStress * uVelocity * uVelocity);
                float x = abs(vLane.x * 2.0 - 1.0);
                float grid = fract(vLane.y * 0.175 + x * 0.125);
                float mark = smoothstep(0.06, 0.1, grid) * (1.0 - smoothstep(0.235, 0.3, grid));
                float fade = smoothstep(2.0, 9.0, d) * (1.0 - smoothstep(62.0, 118.0, d));
                float a = (0.09 + mark * 0.78) * (1.0 - smoothstep(0.62, 1.0, x)) * fade;
                vec3 col = mix(vec3(0.05, 1.0, 0.96), vec3(1.0, 0.32, 0.08), warning);
                gl_FragColor = vec4(col * a, a);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol"),
        uniforms = listOf("uVP", "uOriginM", "uLengthM", "uVelocity"),
    )

    // 9. Translucent Fresnel scanline ghost bike shader (Web line.ts paceBike)
    val ghost = Shader(
        vert = """
            precision highp float;
            attribute vec3 aPos;
            attribute vec3 aNorm;
            attribute vec2 aUv;
            attribute vec3 aCol;
            uniform mat4 uMVP;
            uniform mat4 uMV;
            varying float vRim;
            void main(){
                vec4 p = uMV * vec4(aPos, 1.0);
                vec3 n = normalize(mat3(uMV[0].xyz, uMV[1].xyz, uMV[2].xyz) * aNorm);
                vRim = pow(1.0 - abs(dot(n, normalize(-p.xyz))), 2.0);
                gl_Position = uMVP * vec4(aPos, 1.0);
            }
        """,
        frag = """
            precision highp float;
            varying float vRim;
            uniform float uFade;
            void main(){
                float stripe = 0.5 + 0.5 * sin(gl_FragCoord.y * 1.4);
                vec3 col = vec3(0.18, 0.95, 1.0) * (0.45 + vRim * 1.2);
                float a = uFade * (0.12 + 0.1 * stripe + 0.42 * vRim);
                gl_FragColor = vec4(col * a, a);
            }
        """,
        attribs = listOf("aPos", "aNorm", "aUv", "aCol"),
        uniforms = listOf("uMVP", "uMV", "uFade"),
    )

    // 10. Full-screen zero-copy speed vignette / nitro rush / impact flash + radial slipstream streaks
    val lens = Shader(
        vert = """
            precision highp float;
            attribute vec2 aPos;
            varying vec2 vUv;
            void main(){
                vUv = aPos * 0.5 + 0.5;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vUv;
            uniform float uSpeed;
            uniform float uNitro;
            uniform float uBurst;
            uniform vec2 uFocus;
            uniform vec3 uImpact;
            void main(){
                vec2 edge = vUv - 0.5;
                vec2 ray = vUv - uFocus;
                float dist = dot(edge, edge);
                float rim = smoothstep(0.08, 0.38, dist);
                float dark = smoothstep(0.12, 0.62, dist) * 0.36;
                vec3 addCol = vec3(0.0);
                if (uNitro > 0.004 || uBurst > 0.004) {
                    float side = smoothstep(0.24, 0.52, abs(edge.x));
                    float wave = 1.0 - smoothstep(0.0, 0.11, abs(length(ray) - (0.74 - 0.64 * uBurst)));
                    addCol += vec3(0.01, 0.28, 0.72) * ((0.22 * rim + 0.30 * side) * uNitro + uBurst * (rim * 0.65 + wave * 0.5));
                }
                if (uImpact.x > 0.008) {
                    float hit = uImpact.x * smoothstep(0.0, 0.48, dist + 0.42 * uImpact.y * edge.x);
                    addCol += vec3(0.95, 0.09, 0.03) * hit * (0.45 + 0.65 * rim);
                }
                float alpha = clamp(dark + length(addCol) * 0.45, 0.0, 0.72);
                vec3 col = addCol / max(alpha, 0.05);
                gl_FragColor = vec4(addCol, dark);
            }
        """,
        attribs = listOf("aPos"),
        uniforms = listOf("uSpeed", "uNitro", "uBurst", "uFocus", "uImpact"),
    )

    // 11. Additive radial slipstream lines driven by distance traveled (works on ES 2.0 & 3.0!)
    val streaks = Shader(
        vert = """
            precision highp float;
            attribute vec3 aLine;
            uniform float uTravel;
            uniform float uSpeed;
            uniform float uNitro;
            uniform float uBurst;
            uniform vec2 uFocus;
            varying vec2 vLine;
            varying vec3 vLight;
            void main(){
                float id = aLine.z;
                float phase = fract(id * 0.618034);
                float seed = fract(id * 0.4142136 + 0.17);
                float t = fract(uTravel * (0.027 + 0.027 * seed) + phase);
                float angle = id * 2.399963 + 0.24 * sin(id * 3.71);
                vec2 dir = vec2(cos(angle), sin(angle));
                vec2 side = vec2(-dir.y, dir.x);
                float energy = smoothstep(0.25, 1.15, uSpeed) * 0.30 + 0.68 * uNitro + 0.76 * uBurst;
                float len = (0.03 + energy * 0.17) * (0.3 + seed);
                float radius = 0.24 + 0.58 * t * t + aLine.x * len;
                float width = (0.0009 + 0.0032 * phase * phase) * (0.7 + uNitro) * radius;
                vec2 point = uFocus + dir * radius + side * (aLine.y - 0.5) * 2.0 * width;
                gl_Position = vec4(point * 2.0 - 1.0, 0.0, 1.0);
                vLine = aLine.xy;
                vec3 tint = mix(vec3(0.19, 0.49, 1.0), vec3(0.76, 1.0, 1.0), seed);
                float gain = smoothstep(0.23, 0.44, radius) * (0.38 + abs(dir.x)) * (0.35 + phase);
                vLight = tint * gain * energy * 1.35;
            }
        """,
        frag = """
            precision highp float;
            varying vec2 vLine;
            varying vec3 vLight;
            void main(){
                float feather = 1.0 - abs(vLine.y * 2.0 - 1.0);
                float taper = smoothstep(0.0, 0.82, vLine.x) * (1.0 - smoothstep(0.82, 1.0, vLine.x));
                gl_FragColor = vec4(vLight * taper * feather, 1.0);
            }
        """,
        attribs = listOf("aLine"),
        uniforms = listOf("uTravel", "uSpeed", "uNitro", "uBurst", "uFocus"),
    )

    // 12. Rain streaks fading smoothly near camera (Orbital Spire & Garage)
    val rain = Shader(
        vert = """
            precision highp float;
            attribute vec3 aPos;
            attribute vec2 aUv;
            uniform mat4 uVP;
            uniform vec3 uOffset;
            uniform vec3 uEye;
            uniform float uHeight;
            varying float vFade;
            varying float vAlpha;
            void main(){
                vec3 p = aPos + uOffset;
                p.y = mod(p.y + uHeight, uHeight) + uOffset.y - uHeight * 0.25;
                float d = length(p - uEye);
                vFade = smoothstep(2.0, 6.5, d) * (1.0 - smoothstep(22.0, 42.0, d));
                vAlpha = aUv.y;
                gl_Position = uVP * vec4(p, 1.0);
            }
        """,
        frag = """
            precision highp float;
            varying float vFade;
            varying float vAlpha;
            uniform vec4 uColor;
            void main(){
                gl_FragColor = vec4(uColor.rgb, uColor.a * vFade * (0.35 + 0.65 * vAlpha));
            }
        """,
        attribs = listOf("aPos", "aUv"),
        uniforms = listOf("uVP", "uOffset", "uEye", "uHeight", "uColor"),
    )

    fun dispose() {
        lit.dispose(); unlit.dispose(); sky.dispose(); asphalt.dispose(); facade.dispose()
        garageFloor.dispose(); flame.dispose(); racingLine.dispose(); ghost.dispose()
        lens.dispose(); streaks.dispose(); rain.dispose()
    }
}
