#include <metal_stdlib>
using namespace metal;

struct BackdropVOut {
    float4 position [[position]];
};

struct BackdropUniforms {
    float2 res;
    float t;
    float mixAmount;
};

vertex BackdropVOut backdropVertex(uint vid [[vertex_id]]) {
    float2 p = float2((vid << 1) & 2, vid & 2);
    BackdropVOut o;
    o.position = float4(p * 2.0 - 1.0, 0.0, 1.0);
    return o;
}

static float2 rot(float2 p, float a) {
    float c = cos(a), s = sin(a);
    return float2(c * p.x - s * p.y, s * p.x + c * p.y);
}

#define tap(v) tex.sample(smp, (v) + 0.5).rgb

static float3 flow(texture2d<float> tex, sampler smp, float2 q) {
    float r = 0.075;
    float3 c = tap(q) * 0.36
        + (tap(q + float2(r, 0)) + tap(q - float2(r, 0)) + tap(q + float2(0, r)) + tap(q - float2(0, r))) * 0.11
        + (tap(q + float2(r, r) * 1.6) + tap(q - float2(r, r) * 1.6) + tap(q + float2(r, -r) * 1.6) + tap(q - float2(r, -r) * 1.6)) * 0.05;
    return c;
}

fragment float4 backdropFragment(BackdropVOut in [[stage_in]],
                                 constant BackdropUniforms &u [[buffer(0)]],
                                 texture2d<float> from [[texture(0)]],
                                 texture2d<float> to [[texture(1)]]) {
    constexpr sampler smp(address::mirrored_repeat, filter::linear);
    float t = u.t;
    float2 p = (in.position.xy - 0.5 * u.res) / max(u.res.x, u.res.y);
    p = rot(p, t * 0.04) * 0.78;
    float2 q = p;
    q += 0.11 * float2(sin(p.y * 3.1 + t * 0.23), cos(p.x * 2.6 - t * 0.19));
    q += 0.07 * float2(sin(q.y * 5.2 - t * 0.15 + 1.7), cos(q.x * 4.7 + t * 0.21 + 0.4));
    q += 0.035 * float2(sin(q.x * 8.3 + t * 0.31), cos(q.y * 7.9 - t * 0.27));
    q = rot(q, 0.35 * sin(t * 0.05 + length(q) * 2.2));
    float3 c = mix(flow(from, smp, q), flow(to, smp, q), u.mixAmount);
    float l = dot(c, float3(0.2126, 0.7152, 0.0722));
    c = mix(float3(l), c, 1.55);
    c = clamp(c, 0.0, 1.0) * 0.82;
    return float4(c, 1.0);
}
