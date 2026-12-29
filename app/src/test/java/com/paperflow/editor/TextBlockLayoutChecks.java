package com.paperflow.editor;

import java.util.Random;

final class TextBlockLayoutChecks {
    private static int n;
    private static void check(boolean ok){n++;if(!ok)throw new AssertionError("Text block check "+n);}
    private static boolean near(float a,float b){return Math.abs(a-b)<.0002f;}
    static int run(){
        n=0;
        check(TextBlockLayout.normalize("a\r\nb\rc\n").equals("a\nb\nc\n"));
        TextBlockLayout.Plan p=TextBlockLayout.plan(new float[]{100,0,80},10,1,100,20,40,300,400);
        check(near(p.scale,1));check(near(p.width,100));check(near(p.advance,13));
        check(near(p.top,31));check(near(p.bottom,68.5f));
        p=TextBlockLayout.plan(new float[]{125,70},10,1,100,20,40,300,400);
        check(near(p.scale,.8f));check(near(p.width,100));
        p=TextBlockLayout.plan(new float[]{100},10,1,100,200.5f,40,300,400);
        check(near(p.width,99.5f));
        try{TextBlockLayout.plan(new float[]{180},10,1,100,20,40,300,400);throw new AssertionError();}
        catch(OriginalTextFit.TooLong expected){check(true);}
        try{TextBlockLayout.plan(new float[]{10,10},10,1,100,20,390,300,400);throw new AssertionError();}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("底部"));}
        try{TextBlockLayout.plan(new float[81],10,1,100,20,40,300,400);throw new AssertionError();}
        catch(IllegalArgumentException expected){check(true);}
        check(near(TextBlockLayout.move(.2f,.6f,.8f),.4f));
        check(near(TextBlockLayout.move(.2f,.6f,-.8f),-.2f));
        check(near(TextBlockLayout.move(.2f,.6f,.1f),.1f));
        check(TextBlockLayout.move(0,1.1f,.2f)==0);
        p=TextBlockLayout.planExact(new float[]{125,0,70},10,20,40,300,400);
        check(near(p.scale,1));check(near(p.width,125));check(near(p.advance,13));
        check(near(p.bottom,68.5f));
        try{TextBlockLayout.planExact(new float[]{281},10,20,40,300,400);throw new AssertionError();}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("右边缘"));}
        try{TextBlockLayout.planExact(new float[]{20,20},10,20,395,300,400);throw new AssertionError();}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("底部"));}
        Random r=new Random(17);
        for(int i=0;i<4000;i++){
            float left=r.nextFloat()*.8f,right=left+r.nextFloat()*(1-left);
            float dx=r.nextFloat()*4-2;
            float moved=TextBlockLayout.move(left,right,dx);
            check(left+moved>=-.0001f);check(right+moved<=1.0001f);
            check(near((right+moved)-(left+moved),right-left));
            float size=4+r.nextFloat()*20,base=.6f+r.nextFloat()*.8f;
            float width=20+r.nextFloat()*250;
            float max=width/base*(.6f+r.nextFloat()*.8f);
            int count=1+r.nextInt(6);
            float[] widths=new float[count];widths[0]=max;
            for(int j=1;j<count;j++)widths[j]=r.nextFloat()*max;
            p=TextBlockLayout.plan(widths,size,base,width,20,50,400,800);
            check(p.width<=width+.0002f);check(p.scale<=base+.0001f);
            check(p.scale>=base*.65f-.0001f);
            check(near(p.bottom,50+(count-1)*size*1.3f+size*.25f));
            check(p.top>=0&&p.bottom<=800);
            float exactWidth=20+r.nextFloat()*350;
            p=TextBlockLayout.planExact(new float[]{exactWidth,0,exactWidth*.7f},
                size,20,50,400,800);
            check(near(p.scale,1));check(near(p.width,exactWidth));
            check(near(p.bottom,50+2*size*1.3f+size*.25f));
            check(p.width<=380);
        }
        return n;
    }
    public static void main(String[] args){System.out.println("Text block layout assertions: "+run()+" passed");}
}
