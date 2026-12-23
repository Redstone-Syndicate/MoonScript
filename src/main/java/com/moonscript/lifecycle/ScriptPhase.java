package com.moonscript.lifecycle;

public enum ScriptPhase {
    PRE_INIT("preInit", false),
    INIT("init", false),
    POST_INIT("postInit", true),
    CLIENT("client", true);

    private final String folderName;
    private final boolean reloadable;

    ScriptPhase(String folderName, boolean reloadable) {
        this.folderName = folderName;
        this.reloadable = reloadable;
    }

    public String getFolderName() {
        return folderName;
    }

    public boolean isReloadable() {
        return reloadable;
    }
}
