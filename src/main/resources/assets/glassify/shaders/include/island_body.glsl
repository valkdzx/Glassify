// The island shader itself, shared by every Minecraft version; core/island.fsh only declares the inputs,
// whose syntax changed in 26.3 (see versions/26.3).

const float SHADOW_MARGIN = 10.0;
const float ARTWORK_RADIUS = 0.22;

// Pipelines may override these with defines. CORNER_RATIO is the corner radius as a fraction of
// half the shorter side: 1.0 is a pill (the island), smaller values give a rounded rectangle (panels).
#ifndef CORNER_RATIO
#define CORNER_RATIO 1.0
#endif
#ifndef BLUR_PX
#define BLUR_PX 5.0
#endif
#ifndef TINT_STRENGTH
#define TINT_STRENGTH 0.38
#endif

// DYNAMIC_CORNER: per-draw parameters packed into the vertex color, so shapes can morph while animating and
// the glass strength can be changed in the settings without recompiling: red = corner ratio,
// green = refraction (0..1 -> 0..28 px), blue = blur in the high 4 bits (0..15 -> 0..16 px) and tint amount in
// the low 4 bits (0 = clear glass, 15 = strongly tinted; 7-8 is the default look). The tint color is then fixed.
#ifdef DYNAMIC_CORNER
#define CORNER (vertexColor.r)
#define TINT vec3(0.043, 0.043, 0.051)
#define REFRACTION (vertexColor.g * 28.0)
#define PACKED_BLUE (floor(vertexColor.b * 255.0 + 0.5))
#define BLUR (floor(PACKED_BLUE / 16.0) / 15.0 * 16.0)
#define TINT_AMOUNT (mod(PACKED_BLUE, 16.0) / 15.0)
#else
#define CORNER CORNER_RATIO
#define TINT (vertexColor.rgb)
#define REFRACTION 14.0
#define BLUR BLUR_PX
#define TINT_AMOUNT 0.5
#endif

float roundedBox(vec2 p, vec2 halfSize, float radius) {
    vec2 q = abs(p) - halfSize + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

#ifdef DROP
// The island attached to a screen edge like a drop, or a MacBook notch: its body flows into the edge through round
// fillets. The quad is the body widened by one fillet on each side, flush with the edge. The edge comes with the
// UVs (see IslandRendering.glass): 0 top, 1 bottom, 2 left, 3 right. DROP_FILLET is the fillet radius as a share of
// the body's corner radius and must match IslandRendering.DROP_FILLET.
const float DROP_FILLET = 0.6;
int dropSide = 0;

/** The point in a frame where the edge is on top (at y = -halfSize.y) and the drop hangs down. */
vec2 dropFrame(vec2 p) {
    if (dropSide == 1) return vec2(p.x, -p.y);
    if (dropSide == 2) return vec2(p.y, p.x);
    if (dropSide == 3) return vec2(p.y, -p.x);
    return p;
}

vec2 dropHalf(vec2 halfSize) {
    return dropSide >= 2 ? halfSize.yx : halfSize;
}

/** The body's corner radius (the fillets take the same share of the quad on both sides). */
float dropRadius(vec2 halfSize, float corner) {
    vec2 h = dropHalf(halfSize);
    return max(corner * min(h.y, h.x / (1.0 + DROP_FILLET * corner)), 1.0);
}

float dropDistance(vec2 p, vec2 halfSize, float radius) {
    vec2 q = dropFrame(p);
    vec2 h = dropHalf(halfSize);
    float fillet = DROP_FILLET * radius;
    // The body reaches past the edge, so its sides run straight into it; a round union then bends them into it.
    float body = roundedBox(q - vec2(0.0, -radius * 0.5), vec2(max(h.x - fillet, 0.5), h.y + radius * 0.5), radius);
    float edge = q.y + h.y;
    vec2 u = max(vec2(fillet - body, fillet - edge), vec2(0.0));
    return max(fillet, min(body, edge)) - length(u);
}

#define SHAPE_RADIUS(halfSize) dropRadius(halfSize, CORNER)
#define SHAPE(p, halfSize, radius) dropDistance(p, halfSize, radius)
#else
#define SHAPE_RADIUS(halfSize) max(min((halfSize).x, (halfSize).y) * CORNER, 1.0)
#define SHAPE(p, halfSize, radius) roundedBox(p, halfSize, radius)
#endif

#if defined(MODE_ICON)
// Vector player icons in a unit square (y down). ICON_ID: 0 play, 1 pause, 2 next, 3 previous,
// 4 shuffle, 5 repeat, 6 repeat one. Distances are in UV units and converted to pixels for anti-aliasing.
const float STROKE = 0.045;

float triangle(vec2 p, vec2 p0, vec2 p1, vec2 p2) {
    vec2 e0 = p1 - p0, e1 = p2 - p1, e2 = p0 - p2;
    vec2 v0 = p - p0, v1 = p - p1, v2 = p - p2;
    vec2 pq0 = v0 - e0 * clamp(dot(v0, e0) / dot(e0, e0), 0.0, 1.0);
    vec2 pq1 = v1 - e1 * clamp(dot(v1, e1) / dot(e1, e1), 0.0, 1.0);
    vec2 pq2 = v2 - e2 * clamp(dot(v2, e2) / dot(e2, e2), 0.0, 1.0);
    float s = sign(e0.x * e2.y - e0.y * e2.x);
    vec2 d = min(min(vec2(dot(pq0, pq0), s * (v0.x * e0.y - v0.y * e0.x)),
                     vec2(dot(pq1, pq1), s * (v1.x * e1.y - v1.y * e1.x))),
                     vec2(dot(pq2, pq2), s * (v2.x * e2.y - v2.y * e2.x)));
    return -sqrt(d.x) * sign(d.y);
}

float segment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
    return length(pa - ba * h);
}

/** Rounded arrow head (open chevron) pointing along dir, tip at the given point. */
float chevron(vec2 p, vec2 tip, vec2 dir) {
    vec2 side = vec2(-dir.y, dir.x);
    vec2 back = tip - dir * 0.11;
    return min(segment(p, tip, back + side * 0.10), segment(p, tip, back - side * 0.10)) - STROKE;
}

float repeatLoop(vec2 p) {
    float loop = abs(roundedBox(p - vec2(0.5), vec2(0.32, 0.19), 0.13)) - STROKE;
    // Open the loop where the arrows point, like the iOS repeat glyph: in those corners only the
    // straight line leading into the arrow head remains.
    if (p.x > 0.62 && p.y < 0.5) {
        loop = segment(p, vec2(0.58, 0.31), vec2(0.72, 0.31)) - STROKE;
    } else if (p.x < 0.38 && p.y > 0.5) {
        loop = segment(p, vec2(0.28, 0.69), vec2(0.42, 0.69)) - STROKE;
    }
    return min(loop, min(chevron(p, vec2(0.74, 0.31), vec2(1.0, 0.0)), chevron(p, vec2(0.26, 0.69), vec2(-1.0, 0.0))));
}

float iconDistance(vec2 p) {
#if ICON_ID == 0
    return triangle(p, vec2(0.30, 0.18), vec2(0.30, 0.82), vec2(0.84, 0.50)) - 0.05;
#elif ICON_ID == 1
    return min(roundedBox(p - vec2(0.33, 0.5), vec2(0.10, 0.32), 0.05),
               roundedBox(p - vec2(0.67, 0.5), vec2(0.10, 0.32), 0.05));
#elif ICON_ID == 2 || ICON_ID == 3
    vec2 q = ICON_ID == 3 ? vec2(1.0 - p.x, p.y) : p;
    return min(triangle(q, vec2(0.10, 0.24), vec2(0.10, 0.76), vec2(0.48, 0.50)),
               triangle(q, vec2(0.48, 0.24), vec2(0.48, 0.76), vec2(0.88, 0.50))) - 0.035;
#elif ICON_ID == 4
    float a = min(min(segment(p, vec2(0.12, 0.31), vec2(0.36, 0.31)), segment(p, vec2(0.36, 0.31), vec2(0.62, 0.69))),
                  segment(p, vec2(0.62, 0.69), vec2(0.80, 0.69)));
    float b = min(min(segment(p, vec2(0.12, 0.69), vec2(0.36, 0.69)), segment(p, vec2(0.36, 0.69), vec2(0.62, 0.31))),
                  segment(p, vec2(0.62, 0.31), vec2(0.80, 0.31)));
    float lines = min(a, b) - STROKE;
    return min(lines, min(chevron(p, vec2(0.88, 0.31), vec2(1.0, 0.0)), chevron(p, vec2(0.88, 0.69), vec2(1.0, 0.0))));
#elif ICON_ID == 5
    return repeatLoop(p);
#elif ICON_ID == 6
    float one = min(segment(p, vec2(0.52, 0.42), vec2(0.52, 0.60)), segment(p, vec2(0.52, 0.42), vec2(0.46, 0.46))) - 0.035;
    return min(repeatLoop(p), one);
#elif ICON_ID == 7
    // Speaker: body, cone and two sound waves.
    float body = roundedBox(p - vec2(0.24, 0.5), vec2(0.08, 0.11), 0.03);
    float cone = triangle(p, vec2(0.24, 0.5), vec2(0.50, 0.20), vec2(0.50, 0.80)) - 0.02;
    vec2 c = p - vec2(0.52, 0.5);
    float waves = min(abs(length(c) - 0.16), abs(length(c) - 0.30)) - STROKE;
    waves = max(waves, 0.06 - c.x);
    waves = max(waves, abs(c.y) - c.x * 1.1);
    return min(min(body, cone), waves);
#elif ICON_ID == 9
    // Library: three rows, like a list.
    float rows = min(min(roundedBox(p - vec2(0.5, 0.28), vec2(0.30, 0.055), 0.055),
                         roundedBox(p - vec2(0.5, 0.50), vec2(0.30, 0.055), 0.055)),
                     roundedBox(p - vec2(0.42, 0.72), vec2(0.22, 0.055), 0.055));
    return rows;
#elif ICON_ID == 10 || ICON_ID == 11
    // Heart (iq's exact heart SDF), filled for 10 and outlined for 11. Mapped so the tip sits low.
    vec2 h = vec2(abs(p.x - 0.5), 0.88 - p.y) * 1.55;
    float heart;
    if (h.y + h.x > 1.0) {
        heart = length(h - vec2(0.25, 0.75)) - 0.35355;
    } else {
        heart = sqrt(min(dot(h - vec2(0.0, 1.0), h - vec2(0.0, 1.0)),
                         dot(h - 0.5 * max(h.x + h.y, 0.0), h - 0.5 * max(h.x + h.y, 0.0)))) * sign(h.x - h.y);
    }
    heart /= 1.55;
#if ICON_ID == 11
    heart = abs(heart) - STROKE * 0.8;
#endif
    return heart;
#elif ICON_ID == 12
    // Glass: a drop, a circle with a pointed top.
    float body = length(p - vec2(0.5, 0.60)) - 0.24;
    float tip = triangle(p, vec2(0.5, 0.12), vec2(0.285, 0.50), vec2(0.715, 0.50));
    return min(body, tip);
#elif ICON_ID == 14
    // Close: a cross.
    return min(segment(p, vec2(0.28, 0.28), vec2(0.72, 0.72)), segment(p, vec2(0.72, 0.28), vec2(0.28, 0.72))) - STROKE * 1.1;
#elif ICON_ID == 15
    // Lyrics: a microphone, like Spotify's lyrics button.
    float head = roundedBox(p - vec2(0.5, 0.34), vec2(0.12, 0.2), 0.12);
    vec2 c = p - vec2(0.5, 0.40);
    float arc = max(abs(length(c) - 0.22) - STROKE, -c.y);
    float stem = segment(p, vec2(0.5, 0.62), vec2(0.5, 0.82)) - STROKE;
    float base = segment(p, vec2(0.36, 0.84), vec2(0.64, 0.84)) - STROKE;
    return min(min(head, arc), min(stem, base));
#elif ICON_ID == 13
    // Island: a pill with a small cover dot inside.
    float pill = abs(roundedBox(p - vec2(0.5), vec2(0.38, 0.17), 0.17)) - STROKE;
    float dot = length(p - vec2(0.33, 0.5)) - 0.08;
    return min(pill, dot);
#elif ICON_ID == 16
    // Devices: a screen outline with a cast triangle below it, like AirPlay / Spotify Connect.
    float screen = abs(roundedBox(p - vec2(0.5, 0.40), vec2(0.38, 0.24), 0.06)) - STROKE;
    float beam = triangle(p, vec2(0.5, 0.70), vec2(0.37, 0.92), vec2(0.63, 0.92)) - 0.02;
    return min(screen, beam);
#elif ICON_ID == 17
    // Palette: a round board with three paint dots and a thumb hole cut out.
    float board = length(p - vec2(0.5)) - 0.36;
    float thumb = length(p - vec2(0.64, 0.66)) - 0.085;
    float dots = min(min(length(p - vec2(0.33, 0.42)) - 0.065, length(p - vec2(0.50, 0.28)) - 0.065),
                     length(p - vec2(0.68, 0.40)) - 0.065);
    return max(board, -min(thumb, dots));
#elif ICON_ID == 18
    // Services: a pair of music notes joined by a beam.
    float head1 = length((p - vec2(0.31, 0.74)) * vec2(1.0, 1.3)) - 0.11;
    float head2 = length((p - vec2(0.71, 0.66)) * vec2(1.0, 1.3)) - 0.11;
    float stems = min(segment(p, vec2(0.41, 0.72), vec2(0.41, 0.24)), segment(p, vec2(0.81, 0.64), vec2(0.81, 0.16))) - STROKE;
    float beam = segment(p, vec2(0.41, 0.25), vec2(0.81, 0.17)) - STROKE * 1.7;
    return min(min(head1, head2), min(stems, beam));
#else
    // Gear: a toothed ring around a hole.
    vec2 c = p - vec2(0.5);
    float angle = atan(c.y, c.x);
    float teeth = smoothstep(0.35, 0.65, abs(fract(angle * 8.0 / 6.2831853) - 0.5) * 2.0);
    float outer = length(c) - (0.31 + 0.08 * teeth);
    return max(outer, 0.13 - length(c));
#endif
}
#endif

#if defined(MODE_LIQUID)
// Liquid glass over a copy of the world (Sampler0, full screen). The quad's UVs only describe the shape;
// the backdrop is looked up by screen position.
const vec2 LIGHT_DIR = vec2(-0.55, -0.83);

const vec2 DISK[12] = vec2[](
    vec2(1.0, 0.0), vec2(0.5, 0.866), vec2(-0.5, 0.866), vec2(-1.0, 0.0), vec2(-0.5, -0.866), vec2(0.5, -0.866),
    vec2(0.5, 0.0), vec2(0.0, 0.5), vec2(-0.5, 0.0), vec2(0.0, -0.5), vec2(0.35, 0.35), vec2(-0.35, -0.35)
);

vec3 blurredBackdrop(vec2 fragPx, vec2 screenSize) {
    vec3 sum = texture(Sampler0, fragPx / screenSize).rgb;
    for (int i = 0; i < 12; i++) {
        sum += texture(Sampler0, (fragPx + DISK[i] * BLUR) / screenSize).rgb;
    }
    return sum / 13.0;
}
#endif

void main() {
    vec2 size = 1.0 / max(vec2(abs(dFdx(texCoord0.x)), abs(dFdy(texCoord0.y))), vec2(1e-6));
    vec2 uv = texCoord0;
#if defined(MODE_LIQUID)
    // More glass settings ride in the integer part of the UVs (see IslandRendering.glass); the shape uses the
    // fraction. u = dispersion (high 4 bits) and saturation (low 4 bits), v = rim light strength.
    vec2 cell = floor(texCoord0);
    uv = texCoord0 - cell;
    float dispersion = floor(cell.x / 16.0) / 15.0 * 0.5;
    // Saturation level 7 is neutral (the colours as they are), 0 halves it, 14 gives 1.5x.
    float saturation = 0.5 + mod(cell.x, 16.0) / 14.0;
    float rimLight = mod(cell.y, 16.0) / 15.0 * 2.0;
#endif
#if defined(DROP)
    // The drop's edge rides in the UVs' integer part (16 per side), next to the rim light.
    dropSide = int(floor(floor(texCoord0.y) / 16.0));
    uv = texCoord0 - floor(texCoord0);
#endif
    vec2 p = (uv - 0.5) * size;

#if defined(MODE_LIQUID)
    vec2 halfSize = size * 0.5;
    float radius = SHAPE_RADIUS(halfSize);
    float d = SHAPE(p, halfSize, radius);
    float coverage = clamp(0.5 - d, 0.0, 1.0);

    // Outward surface normal from the distance field.
    vec2 e = vec2(1.0, 0.0);
    vec2 normal = normalize(vec2(
        SHAPE(p + e.xy, halfSize, radius) - SHAPE(p - e.xy, halfSize, radius),
        SHAPE(p + e.yx, halfSize, radius) - SHAPE(p - e.yx, halfSize, radius)) + 1e-5);

    // Like a lens, the glass bends light most near its rim and barely at the centre.
    float depthIn = clamp(-d / radius, 0.0, 1.0);
    float bend = pow(1.0 - depthIn, 3.0);
    // The bend is in screen pixels, so on a small shape (the compact island) the full strength would pull in the
    // backdrop from far outside it and smear colours: limit it to a share of the shape's own radius.
    float refraction = min(REFRACTION, radius * 0.35);
    vec2 offset = -normal * bend * refraction;

#ifdef OPAQUE_FILL
    // Opaque themes: the theme color (Sampler0 is 1x1), a touch lighter at the top.
    vec3 color = texture(Sampler0, vec2(0.5)).rgb * mix(1.15, 0.92, uv.y);
    const float LIGHT = 0.5;
#else
    const float LIGHT = 1.0;
    // Local (UV-space) offsets to screen space: UV y may run opposite to screen y depending on the backend.
    vec2 axis = vec2(sign(dFdx(texCoord0.x)), sign(dFdy(texCoord0.y)));
    vec2 screenSize = vec2(textureSize(Sampler0, 0));
    vec2 frag = gl_FragCoord.xy;

    // Slight colour fringing where the bend is strong. Away from the rim the three lookups would be the same,
    // so the inside of big panels blurs once instead of three times (a full-screen panel is a lot of pixels).
    // The colour fringe also fades out on small shapes, where it reads as a rainbow edge rather than glass.
    dispersion *= smoothstep(14.0, 48.0, radius);
    vec3 color;
    if (bend * refraction * dispersion > 0.25) {
        color = vec3(
            blurredBackdrop(frag + offset * axis * (1.0 + dispersion), screenSize).r,
            blurredBackdrop(frag + offset * axis, screenSize).g,
            blurredBackdrop(frag + offset * axis * (1.0 - dispersion), screenSize).b);
    } else {
        color = blurredBackdrop(frag + offset * axis, screenSize);
    }

    float luma = dot(color, vec3(0.299, 0.587, 0.114));
    color = mix(vec3(luma), color, saturation);
    // Tint harder over bright backdrops (snow, sky) so white text on the island stays readable.
    // TINT_AMOUNT 0.5 gives the pipeline's TINT_STRENGTH; 0 is nearly clear glass, 1 nearly opaque.
    float tintStrength = min(TINT_STRENGTH * 2.0 * TINT_AMOUNT, 0.92);
    float readability = 0.35 * smoothstep(0.45, 0.95, luma) * (0.3 + 0.7 * TINT_AMOUNT);
    color = mix(color, TINT, clamp(tintStrength + readability, 0.0, 0.95));
#endif

    // Light: a bright rim facing the light, a softer one opposite, and a gentle sheen on top.
    float rim = 1.0 - smoothstep(0.0, 2.2, -d);
    float facing = max(dot(normal, LIGHT_DIR), 0.0);
    float away = max(dot(normal, -LIGHT_DIR), 0.0);
    float highlight = rim * (0.18 + 0.62 * pow(facing, 2.0) + 0.22 * pow(away, 3.0));
    float sheen = pow(clamp(1.0 - uv.y * 1.6, 0.0, 1.0), 2.5) * 0.10;
    // A wider soft glow inside the lit edge sells the thickness of the glass.
    float innerGlow = (1.0 - smoothstep(0.0, min(radius, 40.0) * 0.6, -d)) * pow(facing, 3.0) * 0.12;
    color += vec3(highlight + sheen + innerGlow) * LIGHT * rimLight;
    // The bent rim band is a touch darker, like the edge of thick glass.
    color *= 1.0 - bend * 0.12;

    vec4 result = vec4(clamp(color, 0.0, 1.0), coverage * vertexColor.a);
#elif defined(MODE_ICON)
    float d = iconDistance(texCoord0) * min(size.x, size.y);
    vec4 result = vertexColor;
    result.a *= clamp(0.5 - d, 0.0, 1.0);
#elif defined(MODE_TEXTURE)
    float radius = min(size.x, size.y) * ARTWORK_RADIUS;
    float d = roundedBox(p, size * 0.5, radius);
    // Covers are ~300 px but often drawn at a few dozen pixels, where plain linear filtering aliases badly.
    // Average a 4x4 grid over the screen pixel's footprint in the texture (a box filter, like a downscaled image).
    vec2 footprint = fwidth(texCoord0);
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 4; i++) {
        for (int j = 0; j < 4; j++) {
            sum += texture(Sampler0, texCoord0 + ((vec2(float(i), float(j)) + 0.5) / 4.0 - 0.5) * footprint);
        }
    }
    vec4 result = sum / 16.0 * vertexColor;
    result.a *= clamp(0.5 - d, 0.0, 1.0);
#elif defined(MODE_SHADOW)
    vec2 halfSize = size * 0.5 - SHADOW_MARGIN;
#if defined(DROP)
    // Only the hanging body casts a shadow: none along the screen edge or under the fillets, and it fades in
    // away from the edge, so the drop doesn't get dark smudges where it meets the edge.
    vec2 q = dropFrame(p);
    vec2 h = dropHalf(halfSize);
    float r = dropRadius(halfSize, CORNER);
    float d = roundedBox(q - vec2(0.0, -r * 0.5), vec2(max(h.x - DROP_FILLET * r, 0.5), h.y + r * 0.5), r);
    float edgeFade = smoothstep(h.y * 0.3, h.y * 2.0, q.y + h.y);
#else
    float d = SHAPE(p, halfSize, SHAPE_RADIUS(halfSize));
    const float edgeFade = 1.0;
#endif
    // Shadows are always black; the color only carries opacity (and the corner ratio with DYNAMIC_CORNER).
    vec4 result = vec4(0.0, 0.0, 0.0, vertexColor.a * edgeFade);
    result.a *= 1.0 - smoothstep(-SHADOW_MARGIN * 0.6, SHADOW_MARGIN, d);
#else
    vec2 halfSize = size * 0.5;
    float d = roundedBox(p, halfSize, max(min(halfSize.x, halfSize.y) * CORNER, 1.0));
    float coverage = clamp(0.5 - d, 0.0, 1.0);
    vec4 result = vertexColor;
#if defined(DYNAMIC_CORNER)
    // The color carries the corner ratio here; the bubble itself is white.
    result.rgb = vec3(1.0);
#endif
#if defined(MODE_GLASS)
    // Sheen on the upper part, fading out towards the middle.
    float sheen = pow(clamp(1.0 - texCoord0.y * 1.8, 0.0, 1.0), 2.0) * 0.16;
    // Slightly darker towards the bottom, like light passing through thick glass.
    float depth = texCoord0.y * 0.10;
    // Thin bright rim just inside the edge, stronger at the top.
    float rim = (1.0 - smoothstep(0.0, 1.6, -d)) * mix(0.42, 0.14, texCoord0.y);
    result.rgb = mix(result.rgb, vec3(1.0), clamp(sheen + rim, 0.0, 1.0));
    result.rgb *= 1.0 - depth;
    result.a = clamp(result.a + rim * 0.5, 0.0, 1.0);
#endif
    result.a *= coverage;
#endif

    if (result.a <= 0.002) {
        discard;
    }
    fragColor = result * ColorModulator;
}
