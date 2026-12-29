package com.paperflow.editor;

/** Responsive layout decisions in available dp, excluding system bars. */
final class LayoutMode {
    static boolean sidePanel(int width,int height){
        return width>=620 && height<500;
    }
    static boolean compact(int width,int height){
        return width<340 || height<560;
    }
    static int toolColumns(int width,int height){
        if(sidePanel(width,height))return 4;
        return width>=480 || height<560 ? 8 : 4;
    }
}
