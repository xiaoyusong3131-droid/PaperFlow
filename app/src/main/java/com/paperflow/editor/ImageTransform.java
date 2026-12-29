package com.paperflow.editor;

/** Image geometry in isotropic visual-page coordinates (x right, y down).
 *  A positive angle is clockwise. A corner resize fixes the opposite corner. */
final class ImageTransform {
    final float cx,cy,w,h,angle;
    ImageTransform(float cx,float cy,float w,float h,float angle){
        this.cx=cx;this.cy=cy;this.w=w;this.h=h;this.angle=normalize(angle);
    }
    static float normalize(float a){
        float n=a%360f;
        return n>=180f?n-360f:n< -180f?n+360f:n;
    }
    private static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
    float[] at(float x,float y){
        double a=Math.toRadians(angle),c=Math.cos(a),s=Math.sin(a);
        return new float[]{cx+(float)(c*x-s*y),cy+(float)(s*x+c*y)};
    }
    float[] corner(int sx,int sy){return at(sx*w/2,sy*h/2);}
    boolean contains(float x,float y,float slop){
        double a=Math.toRadians(angle),c=Math.cos(a),s=Math.sin(a);
        float dx=x-cx,dy=y-cy;
        return Math.abs(c*dx+s*dy)<=w/2+slop&&Math.abs(-s*dx+c*dy)<=h/2+slop;
    }
    ImageTransform move(float dx,float dy,float pageW,float pageH){
        // Keep the center reachable. A previously cropped image can be moved back in
        // without jumping as soon as the finger touches it.
        return new ImageTransform(clamp(cx+dx,Math.min(0,cx),Math.max(pageW,cx)),
            clamp(cy+dy,Math.min(0,cy),Math.max(pageH,cy)),w,h,angle);
    }
    ImageTransform rotate(float x0,float y0,float x1,float y1){
        if(Math.hypot(x1-cx,y1-cy)<.001)return this;
        double start=Math.atan2(y0-cy,x0-cx),end=Math.atan2(y1-cy,x1-cx);
        return new ImageTransform(cx,cy,w,h,angle+(float)Math.toDegrees(end-start));
    }
    ImageTransform scale(int sx,int sy,float dx,float dy,float minLong,float maxLong,
                         float pageW,float pageH){
        float[] a=corner(-sx,-sy),b=corner(sx,sy);
        double vx=b[0]-a[0],vy=b[1]-a[1],len=vx*vx+vy*vy;
        if(len<1e-10)return this;
        float longSide=Math.max(w,h);
        float lo=Math.min(1,minLong/longSide),hi=Math.max(1,maxLong/longSide);
        // The center travels along the corner diagonal. Limit the range so that
        // the image remains reachable, but never snap an already cropped image.
        float[] limits={lo,hi};
        limitCenter(limits,cx,(float)vx/2,Math.min(0,cx),Math.max(pageW,cx));
        limitCenter(limits,cy,(float)vy/2,Math.min(0,cy),Math.max(pageH,cy));
        float f=clamp((float)(1+(dx*vx+dy*vy)/len),limits[0],limits[1]);
        return new ImageTransform(cx+(float)vx*(f-1)/2,cy+(float)vy*(f-1)/2,w*f,h*f,angle);
    }
    private static void limitCenter(float[] limits,float center,float step,float lo,float hi){
        if(Math.abs(step)<1e-8f)return;
        float a=1+(lo-center)/step,b=1+(hi-center)/step;
        limits[0]=Math.max(limits[0],Math.min(a,b));
        limits[1]=Math.min(limits[1],Math.max(a,b));
    }
    boolean differs(ImageTransform other){
        return Math.abs(cx-other.cx)>.05f||Math.abs(cy-other.cy)>.05f||
            Math.abs(w-other.w)>.05f||Math.abs(h-other.h)>.05f||
            Math.abs(normalize(angle-other.angle))>.05f;
    }
}
