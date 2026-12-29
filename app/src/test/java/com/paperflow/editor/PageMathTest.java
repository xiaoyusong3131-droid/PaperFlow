package com.paperflow.editor;
import org.junit.Test;
import static org.junit.Assert.*;
public class PageMathTest {
    @Test public void pageIndexClampsAtBothEnds() {
        assertEquals(0, PageMath.index(-1, 12));
        assertEquals(11, PageMath.index(12, 12));
        assertEquals(5, PageMath.index(5, 12));
        assertEquals(0, PageMath.index(1, 0));
    }
    @Test public void rotatedCornersIncludeCropOrigin() {
        float[] expected = {10,220, 10,20, 110,20, 110,220};
        for (int i=0;i<4;i++) {
            float[] p=PageMath.toPdf(0,0,10,20,100,200,i*90);
            assertEquals(expected[2*i],p[0],0.001);
            assertEquals(expected[2*i+1],p[1],0.001);
        }
    }
    @Test public void visualDimensionsSwap() {
        assertEquals(200f, PageMath.visualWidth(100,200,90),0.001);
        assertEquals(100f, PageMath.visualHeight(100,200,270),0.001);
        assertEquals(100f, PageMath.visualWidth(100,200,180),0.001);
    }
}
