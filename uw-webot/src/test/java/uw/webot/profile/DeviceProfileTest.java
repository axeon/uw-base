package uw.webot.profile;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceProfileTest {

    @Test
    void testOf_SameInstanceKey_SameProfile() {
        WebotDeviceProfile first = WebotDeviceProfile.of("instance-1", null, null);
        assertEquals(first, WebotDeviceProfile.of("instance-1", null, null));
        assertEquals("zh-CN", first.locale());
        assertEquals("Asia/Shanghai", first.timezone());
    }

    @Test
    void testOf_DifferentInstanceKeys_DifferentSeeds() {
        assertNotEquals(WebotDeviceProfile.of("instance-1", null, null).canvasSeed(),
                WebotDeviceProfile.of("instance-2", null, null).canvasSeed());
    }

    @Test
    void testOf_LocaleAndTimezoneGiven_Used() {
        WebotDeviceProfile profile = WebotDeviceProfile.of("instance-1", "en-US", "America/New_York");
        assertEquals("en-US", profile.locale());
        assertEquals("America/New_York", profile.timezone());
    }

    @Test
    void testUserAgent_ChromeMajorGiven_NoHeadlessMarker() {
        WebotDeviceProfile profile = WebotDeviceProfile.of("instance-1", null, null);
        assertFalse(profile.userAgent(159).contains("HeadlessChrome"));
        assertTrue(profile.userAgent(159).contains("Chrome/159.0.0.0"));
    }

    @Test
    void testMajorOf_VersionString_MajorNumber() {
        assertEquals(159, WebotDeviceProfile.majorOf("159.0.8154.6"));
        assertEquals(159, WebotDeviceProfile.majorOf("159"));
    }

    @Test
    void testViewportHeight_DefaultProfile_FitsScreen() {
        WebotDeviceProfile profile = WebotDeviceProfile.of("instance-1", null, null);
        assertTrue(profile.viewportHeight() >= 600);
        assertTrue(profile.viewportHeight() < profile.screenHeight());
    }

}
