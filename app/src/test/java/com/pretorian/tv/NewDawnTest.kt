package com.pretorian.tv

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 3.0.2.9 NEW DAWN: device id from ANDROID_ID, design switch, the update keeps playlists and logins. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NewDawnTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    @Before fun setUp() { Prefs.init(ctx); DeviceIdentity.init(ctx) }

    @Test fun androidIdGivesTheSameUuidEveryTime() {
        val a = DeviceIdentity.uuidFrom("3f2a9c01b7e4d5aa")
        assertEquals(a, DeviceIdentity.uuidFrom("3f2a9c01b7e4d5aa"))
        assertEquals(a, DeviceIdentity.uuidFrom("3F2A9C01B7E4D5AA"))
        assertTrue(DeviceIdentity.isUuid(a))
        assertNotEquals(a, DeviceIdentity.uuidFrom("3f2a9c01b7e4d5ab"))
        assertFalse(a.contains("3f2a9c01"))   // the raw Android ID never appears in the id
    }

    @Test fun designSwitchKeepsPlaylistsAndLogins() {
        val pl = Playlist("p1", "TREX", SourceType.XTREAM, server = "http://example.invalid:8080", user = "u", pass = "secret", active = true)
        Store.savePlaylists(ctx, listOf(pl))
        Nd.set("navy"); assertFalse(Nd.on)
        Nd.set("nd"); assertTrue(Nd.on)
        val back = Store.playlists(ctx).single()
        assertEquals("TREX", back.name); assertEquals("u", back.user); assertEquals("secret", back.pass)
        assertEquals("http://example.invalid:8080", back.server)
    }

    @Test fun homeKeepsTvAndSettings() {
        NdHomeItems.setHidden("tv", true); NdHomeItems.setHidden("settings", true); NdHomeItems.setHidden("sport", true)
        val v = NdHomeItems.visible()
        assertTrue("tv" in v); assertTrue("settings" in v); assertFalse("sport" in v)
        NdHomeItems.setHidden("sport", false)
    }
}

class NewDawnPlainTest {
    @org.junit.Test fun macFromPhoneIsCleaned() {
        org.junit.Assert.assertEquals("00:1A:79:AA:BB:CC", PhoneLink.cleanMac("001a79aabbcc"))
        org.junit.Assert.assertEquals("00:1A:79:AA:BB:CC", PhoneLink.cleanMac(" 00-1A-79-AA-BB-CC "))
        org.junit.Assert.assertEquals("", PhoneLink.cleanMac("hello"))
    }
    @org.junit.Test fun groupLabelsAreCut() {
        org.junit.Assert.assertEquals("SPORT", ndGroupLabel("Sport"))
        org.junit.Assert.assertEquals("EX-YU FILMSKI K.", ndGroupLabel("Ex-Yu filmski kanali HD")); org.junit.Assert.assertEquals("RECENTLY WATCHED", ndGroupLabel("Recently watched"))
    }
}

class SearchFoldTest {
    @org.junit.Test fun cyrillicAndTypos() {
        org.junit.Assert.assertEquals("hbo", SearchFold.latin("ХБО").lowercase())
        org.junit.Assert.assertTrue(SearchFold.near("the simpsons", "simsons"))
        org.junit.Assert.assertTrue(SearchFold.near("the simpsons", "simpsonz"))
        org.junit.Assert.assertFalse(SearchFold.near("the simpsons", "sim"))
        org.junit.Assert.assertFalse(SearchFold.near("the simpsons", "samsung"))
    }
}

class NightLockTest {
    @org.junit.Test fun windows() {
        org.junit.Assert.assertTrue(NightLock.inNight(23, 1)); org.junit.Assert.assertTrue(NightLock.inNight(3, 1))
        org.junit.Assert.assertFalse(NightLock.inNight(6, 1)); org.junit.Assert.assertFalse(NightLock.inNight(12, 1))
        org.junit.Assert.assertFalse(NightLock.inNight(23, 0))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NewDawnBackupTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    @Before fun setUp() { Prefs.init(ctx) }

    @Test fun pinNeverLeavesTheBox() {
        Lock.setPin("4321")
        val withPass = Backup.export(ctx, "secret-pass")
        val plain = Backup.export(ctx, null)
        assertFalse(plain.contains("pin_hash")); assertFalse(plain.contains("pin_salt"))
        // restore keeps this box's PIN
        Backup.restore(ctx, withPass, "secret-pass")
        assertNull(Lock.check("4321"))
        assertTrue(Backup.beforeFile(ctx).exists())
    }
}

class EpgMatchTest {
    @org.junit.Test fun scores() {
        org.junit.Assert.assertEquals(100, EpgMatch.score("BA: N1 HD", "N1"))
        org.junit.Assert.assertTrue(EpgMatch.score("DE | ZDF FHD", "ZDF") > 90)
        org.junit.Assert.assertTrue(EpgMatch.score("Arena Sport 1", "Arena Sport 2") < 70)
        org.junit.Assert.assertEquals(0, EpgMatch.score("", "ZDF"))
    }
}
