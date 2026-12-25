package com.example;

import static org.junit.Assert.*;
import org.junit.Test;

public final class PdfAdConsentGateTest {
    private final Object owner = new Object();

    private long start(PdfAdConsentGate gate) {
        long token = gate.begin(owner);
        assertTrue(gate.tryStart(owner, token));
        return token;
    }

    private void resolve(PdfAdConsentGate gate, long token, boolean successful, boolean sdkAllows) {
        assertTrue(gate.complete(owner, token, successful, sdkAllows));
        assertTrue(gate.finishOperation(token));
    }

    @Test public void initialAndPendingBlockEvenIfGmaAlreadyReady() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        assertFalse(gate.mayInitialize(owner, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
        start(gate);
        assertFalse(gate.mayInitialize(owner, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void currentSuccessfulPositiveResultThenSdkInitializationAllowsAds() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        resolve(gate, start(gate), true, true);
        assertTrue(gate.mayInitialize(owner, true));
        assertFalse(gate.mayRequestAds(owner, false, true));
        assertTrue(gate.mayRequestAds(owner, true, true));
        assertFalse(gate.mayRequestAds(owner, true, false));
        assertFalse(gate.mayInitialize(owner, false));
    }

    @Test public void positiveCachedPermissionNeverOverridesFailure() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        resolve(gate, start(gate), false, true);
        assertFalse(gate.mayInitialize(owner, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void negativeConsentResultNeverAllowsAds() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        resolve(gate, start(gate), true, false);
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void privacyChangeImmediatelyRevokesAndIgnoresStaleCallbacks() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        long first = start(gate);
        resolve(gate, first, true, true);
        assertTrue(gate.mayRequestAds(owner, true, true));
        long next = start(gate);
        assertFalse(gate.mayRequestAds(owner, true, true));
        assertFalse(gate.complete(owner, first, true, true));
        assertTrue(gate.isPending(owner, next));
        resolve(gate, next, true, false);
        assertFalse(gate.mayRequestAds(owner, true, true));
        assertFalse(gate.complete(owner, next, true, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void closingOwnerInvalidatesPendingAndPreviouslyAllowedState() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        long token = start(gate);
        assertTrue(gate.close(owner));
        assertFalse(gate.complete(owner, token, true, true));
        assertFalse(gate.mayInitialize(owner, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
        assertTrue(gate.finishOperation(token));
        resolve(gate, start(gate), true, true);
        assertTrue(gate.close(owner));
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void newActivityImmediatelyRevokesAnAlreadyAllowedOldActivity() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        resolve(gate, start(gate), true, true);
        assertTrue(gate.mayRequestAds(owner, true, true));
        Object nextOwner = new Object();
        long next = gate.begin(nextOwner);
        assertFalse(gate.mayRequestAds(owner, true, true));
        assertFalse(gate.mayRequestAds(nextOwner, true, true));
        assertTrue(gate.tryStart(nextOwner, next));
        assertTrue(gate.complete(nextOwner, next, true, true));
        assertTrue(gate.finishOperation(next));
        assertTrue(gate.mayRequestAds(nextOwner, true, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void secondOwnerRevokesPriorAdsAndSerializesUmpUntilStaleCallbackFinishes() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        resolve(gate, start(gate), true, true);
        Object other = new Object();
        long refresh = start(gate);
        long waiting = gate.begin(other);
        assertFalse(gate.mayRequestAds(owner, true, true));
        assertFalse(gate.mayRequestAds(other, true, true));
        assertFalse(gate.tryStart(other, waiting));
        assertFalse(gate.complete(other, waiting, true, true));
        assertFalse(gate.close(owner));
        assertFalse(gate.complete(owner, refresh, true, true));
        assertFalse(gate.finishOperation(waiting));
        assertTrue(gate.finishOperation(refresh));
        assertTrue(gate.tryStart(other, waiting));
        assertFalse(gate.tryStart(other, waiting));
        assertFalse(gate.finishOperation(refresh));
        assertTrue(gate.complete(other, waiting, true, true));
        assertTrue(gate.finishOperation(waiting));
        assertTrue(gate.mayRequestAds(other, true, true));
        assertFalse(gate.mayRequestAds(owner, true, true));
    }

    @Test public void latestOwnerSupersedesQueuedOwnerAndOldCloseCannotUnlockInFlightSdk() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        long active = start(gate);
        Object queued = new Object(), latest = new Object();
        long discarded = gate.begin(queued);
        long wanted = gate.begin(latest);
        assertFalse(gate.tryStart(queued, discarded));
        assertFalse(gate.tryStart(latest, wanted));
        assertFalse(gate.close(owner));
        assertFalse(gate.close(queued));
        assertTrue(gate.finishOperation(active));
        assertFalse(gate.tryStart(queued, discarded));
        assertTrue(gate.tryStart(latest, wanted));
        assertFalse(gate.complete(queued, discarded, true, true));
        assertTrue(gate.complete(latest, wanted, false, true));
        assertTrue(gate.finishOperation(wanted));
        assertFalse(gate.mayRequestAds(latest, true, true));
    }
    @Test public void delayedConsentOrSdkReadyCannotRequestAdsWhilePaused() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        PdfAdConsentGate.RequestSession session = new PdfAdConsentGate.RequestSession();
        session.resume();
        long token = start(gate);
        session.pause();
        resolve(gate, token, true, true);
        assertTrue(gate.mayRequestAds(owner, true, true));
        assertFalse(session.mayRequest());
        session.resume();
        assertTrue(session.mayRequest());
    }

    @Test public void callbacksFromPreviousForegroundOrConsentGenerationStayStale() {
        PdfAdConsentGate.RequestSession session = new PdfAdConsentGate.RequestSession();
        session.resume();
        long first = session.generation();
        assertTrue(session.isCurrent(first));
        session.pause();
        assertFalse(session.isCurrent(first));
        session.resume();
        assertFalse(session.isCurrent(first));
        long second = session.generation();
        assertTrue(session.isCurrent(second));
        session.invalidate();
        assertFalse(session.isCurrent(second));
    }

    @Test public void sdkFailureRemainsClosedAcrossResumeUntilExplicitRetry() {
        PdfAdConsentGate.RequestSession session = new PdfAdConsentGate.RequestSession();
        session.resume();
        long old = session.generation();
        session.fail();
        assertFalse(session.mayRequest());
        session.pause();
        session.resume();
        assertFalse(session.mayRequest());
        session.retry();
        assertTrue(session.mayRequest());
        assertFalse(session.isCurrent(old));
    }
    @Test public void backgroundPresentationReleasesLaneWithoutGrantAndRefreshesOnResume() {
        PdfAdConsentGate gate = new PdfAdConsentGate();
        PdfAdConsentGate.RequestSession session = new PdfAdConsentGate.RequestSession();
        assertFalse(session.isForeground());
        session.resume();
        long first = start(gate);
        session.pause();
        // UMP update succeeded but form must not be presented in background.
        assertFalse(session.isForeground());
        resolve(gate, first, false, true);
        assertFalse(gate.mayInitialize(owner, true));
        session.resume();
        assertTrue(session.isForeground());
        long next = start(gate);
        assertFalse(gate.complete(owner, first, true, true));
        resolve(gate, next, true, true);
        assertTrue(session.mayRequest() && gate.mayInitialize(owner, true));
    }
}
