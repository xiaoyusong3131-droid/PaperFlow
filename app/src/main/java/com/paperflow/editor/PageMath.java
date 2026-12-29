package com.paperflow.editor;

/** Coordinates: normalized screen space, origin at top left of rotated crop box. */
final class PageMath {
    static int rotation(int r) {
        r = ((r % 360) + 360) % 360;
        return (r == 90 || r == 180 || r == 270) ? r : 0;
    }
    static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
    static int index(int requested, int count) {
        return count <= 0 ? 0 : Math.max(0, Math.min(count - 1, requested));
    }
    static float visualWidth(float w, float h, int r) {
        return rotation(r) % 180 == 0 ? w : h;
    }
    static float visualHeight(float w, float h, int r) {
        return rotation(r) % 180 == 0 ? h : w;
    }
    static float[] toPdf(float u, float v, float x, float y, float w, float h, int r) {
        switch (rotation(r)) {
            case 90: return new float[]{x+v*w, y+u*h};
            case 180: return new float[]{x+(1-u)*w, y+v*h};
            case 270: return new float[]{x+(1-v)*w, y+(1-u)*h};
            default: return new float[]{x+u*w, y+(1-v)*h};
        }
    }
}
