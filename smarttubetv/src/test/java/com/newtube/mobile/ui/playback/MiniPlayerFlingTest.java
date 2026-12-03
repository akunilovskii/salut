package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MiniPlayerFlingTest {
    @Test public void releaseVelocityDeterminesTheDirectionAfterAReversal() {
        assertEquals(208f, MiniPlayerFling.releaseCoordinate(147f, -61f, 1000f, 8f, 208f, 1f), 0f);
    }

}
