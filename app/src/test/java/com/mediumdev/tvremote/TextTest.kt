package com.mediumdev.tvremote

import com.mediumdev.tvremote.atv.Edit
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.atv.TvField
import com.mediumdev.tvremote.data.KnownApps
import com.mediumdev.tvremote.data.TvApp
import com.mediumdev.tvremote.net.Links
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    @Test fun onlyWhatChangedIsTyped() {
        assertEquals(Edit(0, "c"), Edit.between("ab", "abc"))
        assertEquals(Edit(1, ""), Edit.between("abc", "ab"))
        assertEquals(Edit(3, ""), Edit.between("abc", ""))
        assertEquals("a corrected word", Edit(2, "he "), Edit.between("teh", "the "))
        assertEquals("the same", Edit(0, ""), Edit.between("abc", "abc"))
        assertEquals("an emoji goes as one", Edit(1, ""), Edit.between("a😀", "a"))
        assertEquals("never half an emoji", Edit(1, "😁"), Edit.between("😀", "😁"))
    }

    @Test fun keysForLetters() {
        assertEquals(29, Keys.typing('a'))
        assertEquals(54, Keys.typing('Z'))
        assertEquals(16, Keys.typing('9'))
        assertNull(Keys.typing('é'))
    }

    @Test fun linksTurnIntoWhatTvsOpen() {
        val watch = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        assertEquals(watch, Links.find("Look: https://youtu.be/dQw4w9WgXcQ?si=abc."))
        assertEquals("$watch&t=43", Links.find("https://youtu.be/dQw4w9WgXcQ?si=abc&t=43"))
        assertEquals(watch, Links.find("https://m.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals(watch, Links.find(watch))
        assertEquals("spotify:track:4uLU6hMCjMI75M1A2tKUQC", Links.find("https://open.spotify.com/intl-de/track/4uLU6hMCjMI75M1A2tKUQC?si=1"))
        assertEquals("https://www.netflix.com/title/80057281", Links.find("Watch https://www.netflix.com/title/80057281"))
        assertNull(Links.find("no link here"))
    }

    @Test fun ownAppsByPackageOrLink() {
        assertEquals("market://launch?id=org.videolan.vlc", Links.forApp(" org.videolan.vlc "))
        assertEquals("plex://home", Links.forApp("plex://home"))
        assertNull(Links.forApp("vlc"))
        assertNull(Links.forApp("two words.here"))
    }

    @Test fun appsHaveNames() {
        assertEquals("Netflix", KnownApps.name("com.netflix.ninja"))
        assertEquals("Cinema", KnownApps.guess("com.example.cinema.tv"))
        assertTrue(KnownApps.isSystem("com.google.android.apps.tv.launcherx"))
        assertTrue(KnownApps.isSystem("com.android.tv.settings"))
        assertFalse(KnownApps.isSystem("com.netflix.ninja"))
        val bravia = TvApp("Netflix", "com.sony.dtv.com.netflix.ninja.com.netflix.ninja.MainActivity")
        assertTrue(bravia.isPackage("com.netflix.ninja"))
        assertFalse(bravia.isPackage("com.netflix"+"x"))
    }

    @Test fun passwordsAreSecret() {
        assertTrue(Remote.secret(TvField("Password", "", 1)))
        assertTrue(Remote.secret(TvField("Enter PIN", "", 1)))
        assertFalse(Remote.secret(TvField("Search for a pink film", "", 1)))
        assertFalse(Remote.secret(null))
    }
}
