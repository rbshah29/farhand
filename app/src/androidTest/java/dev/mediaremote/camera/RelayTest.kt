package dev.mediaremote.camera

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.mediaremote.data.Vault
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class RelayTest {
    @Test fun onlyServersWithAPasswordAreRelays() {
        val body = """{"iceServers":[{"urls":["stun:a:1"]},{"urls":["turn:b:2","turns:b:3"],"username":"u","credential":"c"}]}"""
        assertEquals(listOf(RelayServer(listOf("turn:b:2", "turns:b:3"), "u", "c")), relayServersFrom(body))
    }

    @Test fun strangeAnswersAreProblemsNotCrashes() {
        listOf("", "[]", "{}", """{"iceServers":[]}""", """{"iceServers":[{"urls":"turn:b","username":"u"}]}""").forEach {
            assertThrows(it, IOException::class.java) { relayServersFrom(it) }
        }
    }

    @Test fun aMalformedKeyIsRefusedWithoutAskingAnyone() {
        assertThrows(RelayKeyException::class.java) { runBlocking { askCloudflare(RelayKey("../x", "secret")) } }
        assertThrows(RelayKeyException::class.java) { runBlocking { askCloudflare(RelayKey("abc", "two\nlines")) } }
    }

    @Test fun theVaultGivesBackOnlyWhatItLocked() {
        val vault = Vault("farhand_test")
        val locked = vault.lock("id\nsecret")
        assertFalse("secret" in locked)
        assertEquals("id\nsecret", vault.unlock(locked))
        assertNull(vault.unlock(locked.replaceRange(4, 8, "AAAA")))
        assertNull(vault.unlock("not base64!"))
        assertNull(vault.unlock(""))
    }
}
