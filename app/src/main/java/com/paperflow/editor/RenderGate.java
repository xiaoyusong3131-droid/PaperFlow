package com.paperflow.editor;
import java.util.concurrent.atomic.AtomicInteger;
final class RenderGate {
    private final AtomicInteger generation=new AtomicInteger();
    int issue(){return generation.incrementAndGet();}
    void invalidate(){generation.incrementAndGet();}
    boolean isCurrent(int token){return generation.get()==token;}
}
