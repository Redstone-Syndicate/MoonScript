package com.moonscript.vm;

import party.iroiro.luajava.LuaException;

public final class LuaErrorFormatter {
    private LuaErrorFormatter() {}

    public static String format(String scriptName, Throwable error) {
        if (error instanceof LuaException) {
            return String.format("[LuaJIT] %s: %s", scriptName, clean(error.getMessage()));
        }
        return String.format("[Internal] %s: %s", scriptName, clean(error.getMessage()));
    }

    private static String clean(String message) {
        if (message == null || message.trim().isEmpty()) {
            return "(no error message)";
        }
        return message.replace("\r", "").trim();
    }
}
