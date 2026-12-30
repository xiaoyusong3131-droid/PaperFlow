package com.paperflow.editor;

/** Layout policy uses the available, inset-adjusted display space in dp. */
final class WorkbenchLayout {
    static int homeWidth(int width){return Math.max(1,Math.min(700,width));}
    static boolean stackHome(int width,float fontScale){return width<360||fontScale>1.25f;}
    static boolean wideHeader(int width,int height){return LayoutMode.sidePanel(width,height)&&width>=760;}
    static boolean autoFold(int width,int height){return !LayoutMode.sidePanel(width,height)&&height<440;}
    static int compactFooterHeight(int height){return Math.max(68,Math.min(148,height/4));}
    static int imageListHeight(int height){return height<400?Math.max(90,height-160):Math.max(90,Math.min(400,height-270));}
}
