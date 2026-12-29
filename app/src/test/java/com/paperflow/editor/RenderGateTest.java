package com.paperflow.editor;
import org.junit.Test;
import static org.junit.Assert.*;
public class RenderGateTest {
    @Test public void onlyNewestPageMayPublish(){
        RenderGate gate=new RenderGate();
        int page2=gate.issue(),page3=gate.issue(),page12=gate.issue();
        assertFalse(gate.isCurrent(page2));
        assertFalse(gate.isCurrent(page3));
        assertTrue(gate.isCurrent(page12));
        gate.invalidate();
        assertFalse(gate.isCurrent(page12));
        assertTrue(gate.isCurrent(gate.issue()));
    }
}
