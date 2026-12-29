package com.paperflow.editor;

/** Original line layout, in PDF page coordinates, independent of screen zoom. */
final class OriginalTextFit {
    // Limit extra horizontal compression relative to the original text's
    // calibrated width; very long replacements need an explicit shorter edit.
    static final float MIN_RELATIVE_WIDTH=.65f;
    static float effectiveSize(float yScale,float xShear,float fallback){
        double n=Math.hypot(yScale,xShear);
        if(Double.isFinite(n)&&n>.0001&&n<=Float.MAX_VALUE)return (float)n;
        return Float.isFinite(fallback)&&fallback>0?fallback:0;
    }
    static final class TooLong extends IllegalArgumentException{
        TooLong(){super("单行替换文字比原文长太多，请换行或缩短内容。已保留原文字号。");}
    }
    static float horizontalScale(float originalWidth,float originalMeasured,
                                 float replacementMeasured,float available){
        if(!positive(originalWidth)||!positive(originalMeasured)||
           !positive(replacementMeasured)||!positive(available))
            throw new IllegalArgumentException("无法识别原文宽度，请重新选择文字");
        // Calibrate fallback font width to the actual original glyph advances.
        double base=(double)originalWidth/originalMeasured;
        double maxScale=(double)available/replacementMeasured;
        double scale=Math.min(base,maxScale);
        if(scale<base*MIN_RELATIVE_WIDTH-1e-6)throw new TooLong();
        if(!Double.isFinite(scale)||scale<=0||scale>Float.MAX_VALUE)
            throw new IllegalArgumentException("原文宽度无效，请重新选择文字");
        return (float)scale;
    }
    /** Invert the original CTM's linear part, then express a page-space
     * rendering matrix and baseline in that local coordinate system. */
    static float[] relativeMatrix(float a,float b,float c,float d,
                                  float ca,float cb,float cc,float cd,float x,float y){
        double det=(double)ca*cd-(double)cb*cc;
        if(!Double.isFinite(det)||Math.abs(det)<1e-8)
            throw new IllegalArgumentException("原文字形变换无效");
        double ia=cd/det,ib=-cb/det,ic=-cc/det,id=ca/det;
        float[] result={(float)(ia*a+ic*b),(float)(ib*a+id*b),
            (float)(ia*c+ic*d),(float)(ib*c+id*d),
            (float)(ia*x+ic*y),(float)(ib*x+id*y)};
        for(float v:result)if(!Float.isFinite(v))
            throw new IllegalArgumentException("原文字形变换无效");
        return result;
    }
    private static boolean positive(float x){return Float.isFinite(x)&&x>0;}
}
