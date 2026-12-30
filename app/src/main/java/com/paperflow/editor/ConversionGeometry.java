package com.paperflow.editor;

/** PDF geometry uses points (1/72 inch), not screen dp or pixels. */
final class ConversionGeometry {
    static final class Page {
        final float width,height,x,y,imageWidth,imageHeight;
        Page(float w,float h,float x,float y,float iw,float ih){
            width=w;height=h;this.x=x;this.y=y;imageWidth=iw;imageHeight=ih;
        }
    }
    // paper: A4, A5, Letter, image ratio. direction: auto, portrait, landscape.
    static Page imagePage(int iw,int ih,int paper,int direction,float margin){
        if(iw<=0||ih<=0||paper<0||paper>3||direction<0||direction>2||!Float.isFinite(margin)||margin<0)
            throw new IllegalArgumentException("无效的图片或页面尺寸");
        float w,h;
        if(paper==3){
            // Keep source aspect ratio within practical PDF page bounds.
            float scale=842f/Math.max(iw,ih);
            w=Math.max(1f,iw*scale);h=Math.max(1f,ih*scale);
        }else if(paper==1){w=420;h=595;}
        else if(paper==2){w=612;h=792;}
        else{w=595;h=842;}
        boolean landscape=direction==2||(direction==0&&iw>ih);
        if((w>h)!=landscape){float t=w;w=h;h=t;}
        float m=Math.min(margin,Math.min(w,h)/4);
        float scale=Math.min((w-2*m)/iw,(h-2*m)/ih);
        float dw=iw*scale,dh=ih*scale;
        return new Page(w,h,(w-dw)/2,(h-dh)/2,dw,dh);
    }
    static int sampleSize(int w,int h,int maxSide,long maxPixels){
        if(w<=0||h<=0||maxSide<1||maxPixels<1)throw new IllegalArgumentException("无效图片尺寸");
        int sample=1;
        while((Math.max(w,h)+(long)sample-1)/sample>maxSide||
            ((w+(long)sample-1)/sample)*((h+(long)sample-1)/sample)>maxPixels){
            if(sample>=1<<29)throw new IllegalArgumentException("图片尺寸过大");
            sample*=2;
        }
        return sample;
    }
}
