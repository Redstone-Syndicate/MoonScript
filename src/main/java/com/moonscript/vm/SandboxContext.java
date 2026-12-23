package com.moonscript.vm;

import party.iroiro.luajava.Lua;

public final class SandboxContext implements AutoCloseable {
    private final Lua lua;
    private boolean closed;

    public SandboxContext(Lua lua) {
        this.lua = lua;
    }

    public Lua getLua() {
        return lua;
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            lua.close();
        }
    }
}
