package com.mediumdev.tvremote.data

import com.mediumdev.tvremote.net.Links

/** Names for apps that a TV reports only by package, and the ones a new TV starts with. */
object KnownApps {
    private val names = linkedMapOf(
        "com.google.android.youtube.tv" to "YouTube",
        "com.netflix.ninja" to "Netflix",
        "com.amazon.amazonvideo.livingroom" to "Prime Video",
        "com.disney.disneyplus" to "Disney+",
        "com.spotify.tv.android" to "Spotify",
        "in.startv.hotstar" to "JioHotstar",
        "com.crunchyroll.crunchyroid" to "Crunchyroll",
        "com.mediumdev.scancore" to "SCANCORE",
        "com.google.android.youtube.tvmusic" to "YouTube Music",
        "com.google.android.youtube.tvkids" to "YouTube Kids",
        "com.google.android.videos" to "Google TV",
        "com.apple.atve.sony.appletv" to "Apple TV",
        "com.apple.atve.androidtv.appletv" to "Apple TV",
        "com.plexapp.android" to "Plex",
        "org.jellyfin.androidtv" to "Jellyfin",
        "tv.emby.embyatv" to "Emby",
        "org.videolan.vlc" to "VLC",
        "org.xbmc.kodi" to "Kodi",
        "tv.twitch.android.app" to "Twitch",
        "com.stremio.one" to "Stremio",
        "com.hbo.hbonow" to "HBO Max",
        "com.wbd.stream" to "HBO Max",
        "com.hulu.livingroomplus" to "Hulu",
        "com.graymatrix.did" to "ZEE5",
        "com.sonyliv" to "SonyLIV",
        "com.suntv.sunnxt" to "Sun NXT",
        "ahaflix.tv" to "aha",
        "com.mxtech.videoplayer.television" to "MX Player",
        "bbc.iplayer.android" to "BBC iPlayer",
        "com.android.vending" to "Play Store",
        "com.google.android.play.games" to "Play Games"
    )
    private val starters = listOf(
        "com.google.android.youtube.tv", "com.netflix.ninja", "com.amazon.amazonvideo.livingroom",
        "com.disney.disneyplus", "com.spotify.tv.android", "in.startv.hotstar"
    )
    // Launchers, settings and dialogs are never "the app that is open".
    private val system = Regex("(?i).*(launcher|tvsettings|tv\\.settings|systemui|packageinstaller|inputmethod|katniss|gms|dreams|\\.setup|tvx|remote\\.service|permissioncontroller).*|android")

    fun name(packageName: String): String? = names[packageName]
    fun isSystem(packageName: String) = packageName.isEmpty() || system.matches(packageName)
    fun starting() = starters.map { TvApp(names.getValue(it), Links.app(it), it) }

    /** Something readable for a package nobody listed: "com.example.cinema.tv" is Cinema. */
    fun guess(packageName: String): String {
        val dull = setOf("com", "org", "net", "in", "tv", "io", "app", "android", "androidtv", "atv", "google", "main", "mobile", "player")
        val word = packageName.split('.').lastOrNull { it.lowercase() !in dull } ?: packageName
        return word.replaceFirstChar { it.uppercase() }
    }
}
