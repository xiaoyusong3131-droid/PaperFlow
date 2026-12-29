package com.paperflow.editor;

import java.util.Random;

final class OriginalTextFitChecks {
    private static int n;
    private static void check(boolean ok){n++;if(!ok)throw new AssertionError("Original text fit "+n);}
    private static boolean near(float a,float b){return Math.abs(a-b)<.0002f;}
    static int run(){
        n=0;
        check(near(OriginalTextFit.effectiveSize(9.25f,0,13),9.25f));
        check(near(OriginalTextFit.effectiveSize(2.75f,0,4),2.75f));
        check(near(OriginalTextFit.effectiveSize(6,8,13),10));
        check(near(OriginalTextFit.effectiveSize(0,0,8),8));
        check(near(OriginalTextFit.effectiveSize(Float.NaN,0,7.5f),7.5f));
        check(OriginalTextFit.effectiveSize(0,0,Float.NaN)==0);
        // Same-length replacement in a font wider than the original.
        check(near(OriginalTextFit.horizontalScale(480,600,600,480),.8f));
        check(near(OriginalTextFit.horizontalScale(480,600,550,480),.8f));
        check(near(OriginalTextFit.horizontalScale(480,600,700,480),480f/700));
        // A tiny remaining margin must not force a rounded font-size guess.
        check(near(OriginalTextFit.horizontalScale(480,600,600,479.5f),479.5f/600));
        try{OriginalTextFit.horizontalScale(480,600,1200,480);throw new AssertionError("Expected TooLong");}
        catch(OriginalTextFit.TooLong e){check(true);}
        try{OriginalTextFit.horizontalScale(480,0,600,480);throw new AssertionError("Expected invalid width");}
        catch(IllegalArgumentException e){check(true);}
        Random r=new Random(16);
        for(int i=0;i<3000;i++){
            float width=10+r.nextFloat()*600, measured=10+r.nextFloat()*900;
            float next=measured*(.5f+r.nextFloat()*.9f);
            float available=width*(.96f+r.nextFloat()*.04f);
            float scale=OriginalTextFit.horizontalScale(width,measured,next,available);
            check(Float.isFinite(scale)&&scale>0);
            check(scale<=width/measured+.0001f);
            check(next*scale<=available+.001f);
            check(scale>=width/measured*OriginalTextFit.MIN_RELATIVE_WIDTH-.0001f);
        }
        return n;
    }
    public static void main(String[] args){System.out.println("Original text fit assertions: "+run()+" passed");}
}
