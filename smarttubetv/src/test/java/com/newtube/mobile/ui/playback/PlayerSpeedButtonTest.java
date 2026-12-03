package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.widget.ImageButton;


import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PlayerSpeedButtonTest {
    private ImageButton button;
    private PlayerData data;
    private float speed;
    private int pickerOpens;

    @Before public void setUp() {
        button = new ImageButton(RuntimeEnvironment.getApplication());
        data = PlayerData.instance(button.getContext());
        data.setAllSpeedEnabled(true);
        speed = 1f;
        PlayerSpeedButton.bind(button, data, () -> speed, value -> {
            speed = value;
            data.setSpeed(value);
            PlayerSpeedButton.refresh(button, value);
        }, () -> pickerOpens++);
    }

    @Test public void tapTogglesTheGlobalLastSpeedWithoutChannelMemory() {
        data.setSpeed(1.75f);
        data.setSpeed(1f);
        button.performClick();
        assertEquals(1.75f, speed, 0f);
        assertTrue(button.isSelected());
        assertEquals(1.75f, data.getSpeed("another-channel"), 0f);
        assertFalse(data.isSpeedPerChannelEnabled());
        assertFalse(data.isSpeedPerVideoEnabled());

        button.performClick();
        assertEquals(1f, speed, 0f);
        assertFalse(button.isSelected());
        assertEquals(1.75f, data.getLastSpeed(), 0f);
        button.performClick();
        assertEquals(1.75f, speed, 0f);
        assertEquals(0, pickerOpens);
    }

    @Test public void longPressOpensTheExistingPickerWithoutChangingSpeed() {
        assertTrue(button.performLongClick());
        assertEquals(1, pickerOpens);
        assertEquals(1f, speed, 0f);
    }

    @Test public void firstTapOpensThePickerWhenNoCustomSpeedWasUsed() {
        button.performClick();
        assertEquals(1, pickerOpens);
        assertEquals(1f, speed, 0f);
    }

}
