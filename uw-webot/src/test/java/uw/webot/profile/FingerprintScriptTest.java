package uw.webot.profile;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FingerprintScriptTest {

    @Test
    void testBuild_Profile_ScriptCarriesProfileValues() {
        WebotDeviceProfile profile = WebotDeviceProfile.of("account-1", null, null);
        String script = WebotFingerprintScript.build(profile);
        assertTrue(script.contains("'webdriver'"));
        assertTrue(script.contains(String.valueOf(profile.hardwareConcurrency())));
        assertTrue(script.contains(String.valueOf(profile.deviceMemory())));
        assertTrue(script.contains(profile.webglRenderer().replace("'", "\\'")));
        assertTrue(script.contains(String.valueOf(profile.canvasSeed())));
        assertFalse(script.contains("%s"));
    }

    @Test
    void testLanguagesOf_ZhLocale_ZhBaseAndEnglish() {
        assertEquals("['zh-CN', 'zh', 'en']", WebotFingerprintScript.languagesOf(WebotDeviceProfile.of("a", "zh-CN", null)));
        assertEquals("['en-US']", WebotFingerprintScript.languagesOf(WebotDeviceProfile.of("a", "en_US", null)));
    }

}
