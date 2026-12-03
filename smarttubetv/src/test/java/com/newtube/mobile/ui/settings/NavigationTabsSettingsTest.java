package com.newtube.mobile.ui.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.misc.PhoneUi;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NavigationTabsSettingsTest {
    private Application mContext;

    @Before public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        PhoneUi.setEnabled(true);
    }

    @After public void tearDown() {
        PhoneUi.setEnabled(false);
    }

    @Test
    public void theMovedHomeSwitchStillReadsTheExistingVisibilityPreference() {
        List<SettingsRow> rows = AppPages.tabs(mContext).rows;
        SettingsRow home = rows.stream().filter(row -> row.kind == SettingsRow.KIND_SWITCH
                && mContext.getString(R.string.header_home).contentEquals(row.title)).findFirst().get();
        SidebarService sidebar = SidebarService.instance(mContext);
        sidebar.enableSection(MediaGroup.TYPE_HOME, false);
        assertFalse(home.checked.getAsBoolean());
        sidebar.enableSection(MediaGroup.TYPE_HOME, true);
        assertTrue(home.checked.getAsBoolean());
    }
}
