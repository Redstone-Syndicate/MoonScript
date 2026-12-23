package com.moonscript.lifecycle;

import com.moonscript.core.ScriptLogger;

import java.util.ArrayList;
import java.util.List;

public final class ReloadTracker {
    public interface RevertableAction {
        String description();
        void apply() throws Exception;
        void revert() throws Exception;
    }

    private final List<RevertableAction> staged = new ArrayList<>();
    private final List<RevertableAction> applied = new ArrayList<>();

    public void record(RevertableAction action) {
        staged.add(action);
    }

    public void applyAll() throws Exception {
        for (RevertableAction action : staged) {
            action.apply();
            applied.add(action);
        }
    }

    public void revertAll() {
        for (int i = applied.size() - 1; i >= 0; i--) {
            RevertableAction action = applied.get(i);
            try {
                action.revert();
            } catch (Exception e) {
                ScriptLogger.error("Failed to revert action '%s': %s",
                    action.description(), e.getMessage());
            }
        }
        applied.clear();
    }

    public int getStagedCount() {
        return staged.size();
    }

    public int getAppliedCount() {
        return applied.size();
    }
}
