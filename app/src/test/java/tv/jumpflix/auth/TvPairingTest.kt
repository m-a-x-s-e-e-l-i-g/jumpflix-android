// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.auth

import com.google.zxing.qrcode.decoder.Decoder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TvPairingTest {
    @Test fun qrContainsOnlyTheChallengeAndEphemeralChannel() {
        val pair = TvPairing()
        val matrix = pair.matrix()
        val decoded = Decoder().decode(Array(matrix.height - 8) { y ->
            BooleanArray(matrix.width - 8) { x -> matrix[x + 4, y + 4] }
        })
        assertEquals(pair.url, decoded.text)
        assertTrue(pair.url.startsWith("https://www.jumpflix.tv/auth/tv#" + GoogleOAuth.challenge(pair.verifier) + "."))
        assertFalse(pair.url.contains(pair.verifier))
        assertNotEquals(pair.topic, TvPairing().topic)
        assertEquals(pair.topic, "realtime:tv-" + pair.url.substringAfterLast('.'))
    }

    @Test fun onlyAcceptOneCodeFormatFromTheExpectedChannel() {
        val pair = TvPairing()
        val msg = JSONObject().put("topic", pair.topic).put("event", "broadcast")
            .put("payload", JSONObject().put("event", "authorize").put("payload", JSONObject().put("code","one-time")))
        assertEquals("one-time", pair.authorization(msg))
        assertNull(TvPairing().authorization(msg))
        msg.getJSONObject("payload").getJSONObject("payload").put("code","bad&input")
        assertNull(pair.authorization(msg))
        msg.getJSONObject("payload").put("event","other")
        assertNull(pair.authorization(msg))
    }
}
