package com.paperflow.editor;

/** Multiline layout and drag constraints in page coordinates, not screen pixels. */
final class TextBlockLayout {
    static final int MAX_LINES=80;
    static final float LINE_SPACING=1.3f;
    static final class Plan {
        final float scale,width,top,bottom,advance;
        Plan(float s,float w,float t,float b,float a){
            scale=s;width=w;top=t;bottom=b;advance=a;
        }
    }
    static String normalize(String text){
        return text.replace("\r\n","\n").replace('\r','\n');
    }
    static Plan plan(float[] widths,float size,float baseScale,float preferredWidth,
                     float x,float baseline,float pageWidth,float pageHeight){
        if(widths.length==0||widths.length>MAX_LINES)
            throw new IllegalArgumentException("每次最多 80 行文字");
        if(!positive(size)||!positive(baseScale)||!positive(preferredWidth)||
           !positive(pageWidth)||!positive(pageHeight)||!Float.isFinite(x)||
           !Float.isFinite(baseline)||x<-.001f||x>=pageWidth||baseline<0||baseline>pageHeight)
            throw new IllegalArgumentException("文字位置无效，请移动文本框后再试");
        float max=0;
        for(float w:widths){
            if(!Float.isFinite(w)||w<0)throw new IllegalArgumentException("无法计算文字宽度");
            max=Math.max(max,w);
        }
        if(!positive(max))throw new IllegalArgumentException("请输入文字");
        float available=Math.min(preferredWidth,pageWidth-x);
        float scale=Math.min(baseScale,available/max);
        if(!positive(scale)||scale<baseScale*OriginalTextFit.MIN_RELATIVE_WIDTH-1e-6f)
            throw new OriginalTextFit.TooLong();
        float advance=size*LINE_SPACING;
        // Existing single lines can be close to a crop edge. Preserve their
        // baseline, but reject new lines that would fall outside the page.
        float top=Math.max(0,baseline-size*.9f);
        float bottom=baseline+(widths.length-1)*advance+size*.25f;
        if(!Float.isFinite(bottom)||(widths.length>1&&bottom>pageHeight+.001f))
            throw new IllegalArgumentException("换行后超出页面底部，请先向上移动文本框或减少行数");
        return new Plan(scale,max*scale,top,Math.min(pageHeight,bottom),advance);
    }
    /** Preserve original glyph proportions. A longer line may use the free
     * page width, but must never be silently compressed to fit. */
    static Plan planExact(float[] widths,float size,float x,float baseline,
                          float pageWidth,float pageHeight){
        if(widths.length==0||widths.length>MAX_LINES)
            throw new IllegalArgumentException("每次最多 80 行文字");
        if(!positive(size)||!positive(pageWidth)||!positive(pageHeight)||
           !Float.isFinite(x)||!Float.isFinite(baseline)||x<-.001f||x>=pageWidth||
           baseline<0||baseline>pageHeight)
            throw new IllegalArgumentException("文字位置无效，请移动文本框后再试");
        float max=0;
        for(float w:widths){
            if(!Float.isFinite(w)||w<0)throw new IllegalArgumentException("无法计算原字体宽度");
            max=Math.max(max,w);
        }
        if(!positive(max))throw new IllegalArgumentException("请输入文字");
        // A small tolerance handles PDF rounding at the crop edge.
        if(max>pageWidth-x+.5f)
            throw new IllegalArgumentException("单行文字长太多，超出页面右边缘。请手动换行或移动文本框；不会缩放原字体。");
        float advance=size*LINE_SPACING;
        float top=Math.max(0,baseline-size*.9f);
        float bottom=baseline+(widths.length-1)*advance+size*.25f;
        if(!Float.isFinite(bottom)||(widths.length>1&&bottom>pageHeight+.001f))
            throw new IllegalArgumentException("换行后超出页面底部，请先向上移动文本框或减少行数");
        return new Plan(1,max,top,Math.min(pageHeight,bottom),advance);
    }
    /** Clamp translation of the whole box, retaining its dimensions. */
    static float move(float start,float end,float delta){
        if(!Float.isFinite(start)||!Float.isFinite(end)||!Float.isFinite(delta)||end<start)
            return 0;
        if(end-start>1)return 0;
        return Math.max(-start,Math.min(1-end,delta));
    }
    private static boolean positive(float x){return Float.isFinite(x)&&x>0;}
}
