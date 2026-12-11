#version 150

// SDF 胶囊着色器（抗锯齿）。几何约定见 flushQuads：
// 旋转矩形半宽 ex = L+0.5（长轴）、ey = r+0.5（短轴）；uv = 局部坐标/半宽 ∈ ±1。
// fwidth(uv) = 1/半宽（轴对齐时精确）→ A = ex, B = ey → L = A-0.5, r = B-0.5。
// 距离：到线段（±L,0）的欧氏距离 − r（胶囊 SDF）；羽化 ≈ 0.5px 渐变。
in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    float A = 1.0 / max(fwidth(texCoord0.x), 1e-5);
    float B = 1.0 / max(fwidth(texCoord0.y), 1e-5);
    float r = max(B - 0.5, 0.0);              // 胶囊半径（px，短轴）
    // 端点圆心到中心的距离 = max(L, r) = A - 0.5（几何端 ex = max(L,r)+0.5，且已轴向镜像）
    float end = max(A - 0.5, 0.0) - r;        // = 胶囊半长 L（圆盘时为 0）

    float px = abs(texCoord0.x) * A - end;      // 距长轴端点圆心的带符号距离（along = uv.x*A）
    float py = abs(texCoord0.y) * B;          // 法向像素距离
    float d  = sqrt(max(px, 0.0) * max(px, 0.0) + py * py) - r;

    // 亚像素元（r<0.5）向内偏移半像素 → 核心满强度，呈现干净的单像素发丝线；
    // 粗元（r≥0.5）不偏移 → 边缘精确、真实宽度
    float shift = min(r, 0.5);
    float cov = clamp(0.5 + shift - d, 0.0, 1.0);

    fragColor = vec4(vertexColor.rgb * vertexColor.a, vertexColor.a) * cov;  // 完全预乘
    if (fragColor.a < 0.005) discard;
}
