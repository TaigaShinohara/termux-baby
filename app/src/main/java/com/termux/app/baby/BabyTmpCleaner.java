package com.termux.app.baby;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.IOException;

/**
 * Deletes old files from a temp folder without touching newer ones. Used for
 * the deferred {@code $PREFIX/tmp} wipe after the app was closed while Baby
 * runs were still stopping: whatever a newer run or session created in the
 * meantime must survive.
 */
public final class BabyTmpCleaner {

    private BabyTmpCleaner() {
    }

    /**
     * Removes the files and folders under {@code dir} that were last
     * modified at or before {@code cutoffMillis}. A folder is removed only
     * when it ends up empty and is itself old enough. Symbolic links are
     * removed as links and never followed. A {@code dir} that is a symbolic
     * link, or not a directory, is left alone.
     */
    public static void clearModifiedBefore(@NonNull File dir, long cutoffMillis) {
        try {
            if (!dir.isDirectory() || isSymbolicLink(dir)) return;
            File[] children = dir.listFiles();
            if (children == null) return;
            for (File child : children) deleteIfOlder(child, cutoffMillis);
        } catch (IOException | SecurityException e) {
            // Nothing to do: the files are simply left for the next start.
        }
    }

    private static boolean deleteIfOlder(@NonNull File file, long cutoffMillis) {
        try {
            if (isSymbolicLink(file)) {
                return file.lastModified() <= cutoffMillis && file.delete();
            }
            if (file.isDirectory()) {
                boolean empty = true;
                File[] children = file.listFiles();
                if (children != null) {
                    for (File child : children) {
                        if (!deleteIfOlder(child, cutoffMillis)) empty = false;
                    }
                }
                return empty && file.lastModified() <= cutoffMillis && file.delete();
            }
            return file.lastModified() <= cutoffMillis && file.delete();
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    private static boolean isSymbolicLink(@NonNull File file) throws IOException {
        File parent = file.getParentFile();
        File candidate = parent == null ? file : new File(parent.getCanonicalFile(), file.getName());
        return !candidate.getCanonicalFile().equals(candidate.getAbsoluteFile());
    }
}
