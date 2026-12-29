package com.paperflow.editor;
import org.junit.Test;
import static org.junit.Assert.*;
public class LayoutModeTest {
    @Test public void phonePortraitShowsTwoRows(){
        assertFalse(LayoutMode.sidePanel(360,720));
        assertEquals(4,LayoutMode.toolColumns(360,720));
    }
    @Test public void landscapeUsesSidePanel(){
        assertTrue(LayoutMode.sidePanel(720,340));
        assertEquals(4,LayoutMode.toolColumns(720,340));
    }
    @Test public void compactAndTabletUseSingleScrollableRow(){
        assertTrue(LayoutMode.compact(320,480));
        assertEquals(8,LayoutMode.toolColumns(320,480));
        assertEquals(8,LayoutMode.toolColumns(800,1000));
    }
}
