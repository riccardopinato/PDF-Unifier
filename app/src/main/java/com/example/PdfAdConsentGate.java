package com.example;

/** Process-wide, main-thread gate for the current Activity owner and one UMP operation. */
final class PdfAdConsentGate {
    private Object owner;
    private long generation;
    private long runningToken;
    private boolean pending;
    private boolean allowed;

    long begin(Object nextOwner) {
        if (nextOwner == null) throw new IllegalArgumentException("Missing consent owner");
        owner = nextOwner;
        pending = true;
        allowed = false;
        return ++generation;
    }

    boolean isOwner(Object candidate) {
        return owner != null && owner == candidate;
    }

    boolean isPending(Object candidate, long token) {
        return isOwner(candidate) && pending && generation == token;
    }

    boolean tryStart(Object candidate, long token) {
        if (runningToken != 0 || !isPending(candidate, token)) return false;
        runningToken = token;
        return true;
    }

    boolean complete(Object candidate, long token, boolean successful, boolean sdkAllowsAds) {
        if (!isPending(candidate, token) || runningToken != token) return false;
        pending = false;
        allowed = successful && sdkAllowsAds;
        return true;
    }

    /** Release the SDK lane only when its matching operation callback has finished. */
    boolean finishOperation(long token) {
        if (token == 0 || runningToken != token) return false;
        runningToken = 0;
        return true;
    }

    boolean mayInitialize(Object candidate, boolean liveSdkAllowsAds) {
        return isOwner(candidate) && !pending && allowed && liveSdkAllowsAds;
    }

    boolean mayRequestAds(Object candidate, boolean sdkInitialized, boolean liveSdkAllowsAds) {
        return mayInitialize(candidate, liveSdkAllowsAds) && sdkInitialized;
    }

    long generation() { return generation; }

    boolean close(Object candidate) {
        if (!isOwner(candidate)) return false;
        owner = null;
        pending = false;
        allowed = false;
        ++generation;
        // A late callback still owns the SDK lane until it actually finishes.
        return true;
    }
    /** Activity-local lifecycle and callback validity; never grants consent itself. */
    static final class RequestSession {
        private boolean foreground;
        private boolean failed;
        private long generation;

        void resume() { foreground = true; }
        void pause() { foreground = false; invalidate(); }
        void invalidate() { ++generation; }
        void fail() { failed = true; invalidate(); }
        // Only a new explicit consent refresh/privacy operation retries SDK failures.
        void retry() { failed = false; invalidate(); }
        boolean hasFailed() { return failed; }
        boolean isForeground() { return foreground; }
        boolean mayRequest() { return isForeground() && !failed; }
        long generation() { return generation; }
        boolean isCurrent(long token) { return token == generation && mayRequest(); }
    }
}
