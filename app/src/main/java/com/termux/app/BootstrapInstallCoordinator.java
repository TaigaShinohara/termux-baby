package com.termux.app;

import java.util.ArrayList;
import java.util.List;

/**
 * Process-wide guard that makes the bootstrap install single-flight.
 *
 * Activities get recreated (language change, dark mode, process of the task
 * being resumed) while the first-run extraction is still going. Every
 * recreated instance asks for the install again; if each of them started its
 * own thread, the second thread would delete the staging directory the first
 * one is still writing to. Instead the first caller starts the work and every
 * later caller only registers itself as a waiter and is told when the single
 * running install finishes.
 *
 * Pure Java on purpose, so it can be unit tested without Android.
 *
 * @param <T> what a waiter is (the activity, its callback and its dialog)
 */
final class BootstrapInstallCoordinator<T> {

    private final Object mLock = new Object();
    private final List<T> mWaiters = new ArrayList<>();
    private boolean mRunning = false;

    /**
     * Registers a waiter.
     *
     * @return true when the caller is the first one and must start the work;
     *         false when an install is already running and will notify this
     *         waiter when it ends.
     */
    boolean join(T waiter) {
        synchronized (mLock) {
            mWaiters.add(waiter);
            if (mRunning) return false;
            mRunning = true;
            return true;
        }
    }

    /**
     * Registers a waiter only if an install is running right now. One atomic
     * step, so a caller can never see "running" and then (after the install
     * finished in between) block on a run that no longer exists.
     *
     * @return true when the waiter was registered; false when nothing runs
     *         (the caller must re-inspect the prefix and may then
     *         {@link #join(Object)} to start).
     */
    boolean joinIfRunning(T waiter) {
        synchronized (mLock) {
            if (!mRunning) return false;
            mWaiters.add(waiter);
            return true;
        }
    }

    boolean isRunning() {
        synchronized (mLock) {
            return mRunning;
        }
    }

    /** The most recently registered waiter (the newest activity), or null. */
    T latest() {
        synchronized (mLock) {
            return mWaiters.isEmpty() ? null : mWaiters.get(mWaiters.size() - 1);
        }
    }

    /** A snapshot of the current waiters, oldest first. */
    List<T> waiters() {
        synchronized (mLock) {
            return new ArrayList<>(mWaiters);
        }
    }

    /** Ends the run and hands back every waiter, oldest first. */
    List<T> finish() {
        synchronized (mLock) {
            List<T> result = new ArrayList<>(mWaiters);
            mWaiters.clear();
            mRunning = false;
            return result;
        }
    }
}
