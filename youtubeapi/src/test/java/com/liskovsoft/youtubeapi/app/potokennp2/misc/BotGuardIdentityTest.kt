package com.liskovsoft.youtubeapi.app.potokennp2.misc

import org.junit.Assert.assertEquals
import org.junit.Test

class BotGuardIdentityTest {
    private val shieldSystem = "Mozilla/5.0 (Linux; Android 11; SHIELD Android TV Build/RQ1A.210105.003; wv)"

    /**
     * The onn's own (Android 14, its model and build) is named as a Shield: by its model, GenerateIT degraded its integrity token. The
     * WebView's engine (Chrome version, "wv", Mobile Safari) stays its own.
     */
    @Test
    fun theOnnIsNamedAsAShield() {
        val onn = "Mozilla/5.0 (Linux; Android 14; onn 4K Pro Streaming Device Build/URO3.260203.035.A1; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/158.0.8127.92 Mobile Safari/537.36"

        assertEquals("$shieldSystem AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/158.0.8127.92 Mobile Safari/537.36",
            BotGuardIdentity.userAgentOf(onn))
    }

    /**
     * A Shield's own stays as it is
     */
    @Test
    fun aShieldStaysAsItIs() {
        val shield = "$shieldSystem AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/158.0.8127.94 Mobile Safari/537.36"

        assertEquals(shield, BotGuardIdentity.userAgentOf(shield))
    }

    /**
     * Amazon's WebView (a Fire TV) keeps its own engine and version too
     */
    @Test
    fun aFireTvKeepsItsEngine() {
        val fireTv = "Mozilla/5.0 (Linux; Android 9; AFTKRT Build/PS7646.4643N; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Version/4.0 Chrome/152.0.7977.120 Mobile Safari/537.36"

        assertEquals("$shieldSystem AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/152.0.7977.120 Mobile Safari/537.36",
            BotGuardIdentity.userAgentOf(fireTv))
    }

    /**
     * One with no system part in parentheses is kept as it is
     */
    @Test
    fun anOddOneIsKept() {
        assertEquals("Dalvik/2.1.0", BotGuardIdentity.userAgentOf("Dalvik/2.1.0"))
    }
}
