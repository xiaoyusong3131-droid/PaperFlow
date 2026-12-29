package com.paperflow.editor;

import java.util.Random;

final class ImageTransformChecks {
    private static int n;
    private static void check(boolean b){n++;if(!b)throw new AssertionError("Image transform check "+n);}
    private static boolean near(float a,float b){return Math.abs(a-b)<.005f;}
    static int run(){
        n=0;
        ImageTransform g=new ImageTransform(300,400,160,90,0);
        ImageTransform moved=g.move(20,-30,600,800);
        check(near(moved.cx,320)&&near(moved.cy,370));
        check(near(moved.w,g.w)&&near(moved.h,g.h)&&near(moved.angle,g.angle));
        moved=g.move(-10000,10000,600,800);
        check(near(moved.cx,0)&&near(moved.cy,800));
        ImageTransform r=g.rotate(300,300,400,400);
        check(near(r.angle,90)&&near(r.cx,g.cx)&&near(r.cy,g.cy));
        check(r.contains(300,475,0)&&!r.contains(375,400,0));
        check(near(ImageTransform.normalize(540),-180));
        check(near(ImageTransform.normalize(-450),-90));
        ImageTransform cross=new ImageTransform(300,400,160,90,179);
        float[] start=cross.at(100,0),end=cross.at(100,4);
        check(near(cross.rotate(start[0],start[1],end[0],end[1]).angle,
            ImageTransform.normalize(179+(float)Math.toDegrees(Math.atan2(4,100)))));
        Random random=new Random(15);
        for(int i=0;i<2000;i++){
            float angle=random.nextFloat()*360-180;
            float w=40+random.nextFloat()*140,h=30+random.nextFloat()*110;
            ImageTransform base=new ImageTransform(300,400,w,h,angle);
            for(int sx:new int[]{-1,1})for(int sy:new int[]{-1,1}){
                float[] a=base.corner(-sx,-sy),b=base.corner(sx,sy);
                float f=.4f+random.nextFloat()*1.6f;
                ImageTransform scaled=base.scale(sx,sy,(b[0]-a[0])*(f-1),
                    (b[1]-a[1])*(f-1),1,2000,600,800);
                float[] fixed=scaled.corner(-sx,-sy);
                check(near(fixed[0],a[0])&&near(fixed[1],a[1]));
                check(near(scaled.w,w*f)&&near(scaled.h,h*f));
                check(near(scaled.w/scaled.h,w/h));
                check(near(scaled.angle,angle));
                check(scaled.contains(scaled.cx,scaled.cy,0));
                check(!base.differs(base.scale(sx,sy,0,0,1,2000,600,800)));
                ImageTransform huge=base.scale(sx,sy,10000*(b[0]-a[0]),10000*(b[1]-a[1]),
                    1,2000,600,800);
                check(huge.cx>=-.005f&&huge.cx<=600.005f&&huge.cy>=-.005f&&huge.cy<=800.005f);
                check(Math.max(huge.w,huge.h)<=2000.005f);
                ImageTransform tiny=base.scale(sx,sy,-10000*(b[0]-a[0]),-10000*(b[1]-a[1]),
                    20,2000,600,800);
                check(Math.max(tiny.w,tiny.h)>=19.995f&&tiny.w>0&&tiny.h>0);
            }
        }
        ImageTransform cropped=new ImageTransform(-20,400,100,80,30);
        check(near(cropped.move(0,0,600,800).cx,-20));
        check(near(cropped.move(50,0,600,800).cx,30));
        return n;
    }
    public static void main(String[] args){System.out.println("Image gesture assertions: "+run()+" passed");}
}
