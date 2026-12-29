package com.paperflow.editor;
public class RegressionChecks {
    static int n=0;
    static void check(boolean v){n++;if(!v)throw new AssertionError("Check "+n);}
    static boolean near(float a,float b){return Math.abs(a-b)<.001;}
    public static void main(String[] args){
        for(int count=0;count<=100;count++){
            for(int i=-2;i<=count+2;i++){
                int p=PageMath.index(i,count);
                check(count==0?p==0:p>=0&&p<count);
                check(p==Math.max(0,Math.min(count-1,i)));
            }
        }
        float[] expected={10,220,10,20,110,20,110,220};
        for(int r=0;r<4;r++){
            float[] p=PageMath.toPdf(0,0,10,20,100,200,r*90);
            check(near(p[0],expected[r*2])&&near(p[1],expected[r*2+1]));
            for(int u=0;u<=10;u++)for(int v=0;v<=10;v++){
                float[] q=PageMath.toPdf(u/10f,v/10f,10,20,100,200,r*90);
                check(q[0]>=9.999&&q[0]<=110.001&&q[1]>=19.999&&q[1]<=220.001);
            }
        }
        RenderGate gate=new RenderGate();
        int previous=gate.issue();
        for(int i=0;i<10000;i++){
            int current=gate.issue();
            check(!gate.isCurrent(previous)&&gate.isCurrent(current));
            previous=current;
        }
        gate.invalidate();check(!gate.isCurrent(previous));
        check(!LayoutMode.sidePanel(360,720)&&LayoutMode.toolColumns(360,720)==4);
        check(LayoutMode.sidePanel(720,340)&&LayoutMode.toolColumns(720,340)==4);
        check(LayoutMode.compact(320,480)&&LayoutMode.toolColumns(320,480)==8);
        check(LayoutMode.toolColumns(800,1000)==8);
        System.out.println("Platform-independent regression assertions: "+n+" passed");
    }
}
