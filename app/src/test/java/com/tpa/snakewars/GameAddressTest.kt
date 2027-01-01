package com.tpa.snakewars

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameAddressTest {
    @Test
    fun acceptsWhatTheHostsScreenShows() {
        assertEquals("http://192.168.1.23:8080", gameUrl("192.168.1.23:8080"))
        assertEquals("http://192.168.1.23:45123", gameUrl("192.168.1.23:45123"))
    }

    @Test
    fun acceptsAFullUrlAndStraySpaces() {
        assertEquals("http://192.168.1.23:8080", gameUrl(" http://192.168.1.23:8080/ "))
    }

    @Test
    fun assumesTheUsualPort() {
        assertEquals("http://10.0.0.5:8080", gameUrl("10.0.0.5"))
    }

    @Test
    fun rejectsAnythingThatIsNotAnAddress() {
        for (bad in listOf("", "hello", "192.168.1", "192.168.1.300", "192.168.1.23:99999", "192.168.1.23:", "example.com/x")) {
            assertNull(bad, gameUrl(bad))
        }
    }

    @Test
    fun aGuestsPageGetsTheirName() {
        assertEquals("http://192.168.1.23:8080/?app=1&name=Ann", pageUrl("http://192.168.1.23:8080", "Ann"))
    }

    @Test
    fun theHostsPageGetsTheKeyToo() {
        assertEquals("http://127.0.0.1:8080/?app=1&name=Ann&host=secret", pageUrl("http://127.0.0.1:8080", "Ann", hostKey = "secret"))
    }

    @Test
    fun aTvOnlyWatches() {
        assertEquals("http://127.0.0.1:8080/?tv", tvPageUrl("http://127.0.0.1:8080"))
    }

    @Test
    fun anyNameSurvivesTheTrip() {
        val url = pageUrl("http://10.0.0.1:8080", " Žofie & #1? ")
        assertEquals("http://10.0.0.1:8080/?app=1&name=%C5%BDofie+%26+%231%3F", url)
    }

    @Test
    fun aMissingNameIsStillSentSoThePageDoesNotAskAgain() {
        assertEquals("http://10.0.0.1:8080/?app=1&name=", pageUrl("http://10.0.0.1:8080", ""))
    }
}
