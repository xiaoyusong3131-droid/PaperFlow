package com.paperflow.editor;
public final class OnlineFontChecks {
    public static void main(String[] args)throws Exception{
        if(!OnlineFontSource.supports("AlibabaPuHuiTi-Regular"))throw new AssertionError();
        if(!"Regular".equals(OnlineFontSource.weight("AlibabaPuHuiTi-Regular")))throw new AssertionError();
        if(OnlineFontSource.weight("AlibabaPuHuiTi-Bold")!=null)throw new AssertionError();
        if(OnlineFontSource.staticTtf(new byte[1024]))throw new AssertionError();
        byte[] header=new byte[1024];header[1]=1;header[5]=1;
        System.arraycopy(new byte[]{103,108,121,102},0,header,12,4);
        if(!OnlineFontSource.staticTtf(header))throw new AssertionError();
        header[5]=2;System.arraycopy(new byte[]{102,118,97,114},0,header,28,4);
        if(OnlineFontSource.staticTtf(header))throw new AssertionError();
        OnlineFontSource.Download download=new OnlineFontSource.Download();download.cancel();
        try{download.check();throw new AssertionError();}catch(java.io.IOException expected){}
        System.out.println("Online font catalog, static header and cancellation checks: 7 passed");
    }
}
