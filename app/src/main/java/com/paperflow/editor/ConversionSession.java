package com.paperflow.editor;

import java.io.InterruptedIOException;

/** Cooperative cancellation; the final editor.open operation is an atomic commit boundary. */
final class ConversionSession {
    private boolean cancelled,committing;
    synchronized boolean cancel(){
        if(committing)return false;
        cancelled=true;return true;
    }
    synchronized boolean isCancelled(){return cancelled;}
    synchronized void check()throws InterruptedIOException{
        if(cancelled)throw new InterruptedIOException("转换已取消");
    }
    synchronized void beginCommit()throws InterruptedIOException{
        check();committing=true;
    }
    static void check(ConversionSession session)throws InterruptedIOException{
        if(session!=null)session.check();
    }
}
