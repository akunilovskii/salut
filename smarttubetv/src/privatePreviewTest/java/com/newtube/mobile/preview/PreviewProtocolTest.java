package com.newtube.mobile.preview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/**
 * Security boundaries unique to preview distribution: metadata shape and credential-free APK hosts.
 */
public class PreviewProtocolTest {
  @Test
  public void acceptsOnlyNumericBuildIds() {
    assertTrue(PreviewChannel.validBuildId("123"));
    assertFalse(PreviewChannel.validBuildId("stable"));
    assertFalse(PreviewChannel.validBuildId("../123"));
  }

  @Test
  public void requiresLowercaseExactLengthDigestsAndHeads() {
    assertTrue(PreviewChannel.validSha256(repeat('a', 64)));
    assertFalse(PreviewChannel.validSha256(repeat('A', 64)));
    assertFalse(PreviewChannel.validSha256(repeat('a', 63)));
    assertTrue(PreviewChannel.validHead(repeat('0', 40)));
    assertFalse(PreviewChannel.validHead(repeat('0', 41)));
  }

  @Test
  public void permitsOnlyHttpsOnDocumentedArtifactHosts() {
    assertTrue(PreviewChannel.allowedDownloadUrl("https", "github.com"));
    assertTrue(PreviewChannel.allowedDownloadUrl("https", "release.blob.core.windows.net"));
    assertTrue(PreviewChannel.allowedDownloadUrl("https", "objects.githubusercontent.com"));
    assertFalse(PreviewChannel.allowedDownloadUrl("http", "github.com"));
    assertFalse(PreviewChannel.allowedDownloadUrl("https", "github.com.evil.example"));
    assertFalse(PreviewChannel.allowedDownloadUrl("https", "blob.core.windows.net"));
    assertFalse(PreviewChannel.allowedDownloadUrl("https", "localhost"));
  }

  @Test
  public void fingerprintHashesAsciiTokenAndTruncatesToThirtyTwoLowercaseHexCharacters() {
    org.junit.Assert.assertEquals(
        "60e05bd1b195af2f94112fa7197a5c88", PreviewChannel.fingerprintForToken(repeat('0', 64)));
  }

  @Test
  public void rejectsArtifactUrlsWithUserInfoOrNonDefaultPorts() throws Exception {
    assertFalse(PreviewChannel.allowed(new URL("https://user@github.com/file.apk")));
    assertFalse(PreviewChannel.allowed(new URL("https://github.com:8443/file.apk")));
    assertTrue(PreviewChannel.allowed(new URL("https://objects.githubusercontent.com/file.apk")));
  }

  @Test
  public void onlyOneDownloadCanOwnThePartialFileAtATime() {
    assertTrue(PreviewChannel.tryAcquireDownloadSlot());
    try {
      assertFalse(PreviewChannel.tryAcquireDownloadSlot());
      assertFalse(PreviewChannel.canCleanPartials());
    } finally {
      PreviewChannel.releaseDownloadSlot();
    }
    assertTrue(PreviewChannel.canCleanPartials());
  }

  @Test
  public void concurrentDownloadStartsHaveOneWinner() throws Exception {
    PreviewChannel.releaseDownloadSlot();
    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(2);
    AtomicInteger winners = new AtomicInteger();
    Runnable contender =
        () -> {
          ready.countDown();
          try {
            start.await();
            if (PreviewChannel.tryAcquireDownloadSlot()) winners.incrementAndGet();
          } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
          } finally {
            done.countDown();
          }
        };
    new Thread(contender, "preview-download-test-a").start();
    new Thread(contender, "preview-download-test-b").start();
    ready.await();
    start.countDown();
    done.await();
    try {
      org.junit.Assert.assertEquals(1, winners.get());
    } finally {
      PreviewChannel.releaseDownloadSlot();
    }
  }

  @Test
  public void throttledCheckWithoutCachedListingReturnsAnErrorInsteadOfNullSuccess() {
    PreviewChannel.deliverCachedOrError(
        (listing, error) -> {
          assertNull(listing);
          assertNotNull(error);
        },
        "Check again");
  }

  private static String repeat(char c, int n) {
    StringBuilder s = new StringBuilder(n);
    for (int i = 0; i < n; i++) s.append(c);
    return s.toString();
  }
}
