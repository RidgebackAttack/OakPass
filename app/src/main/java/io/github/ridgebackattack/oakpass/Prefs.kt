package io.github.ridgebackattack.oakpass

import android.content.Context
import android.content.SharedPreferences

/** Einstellungen dieses Geräts (werden nicht synchronisiert). */
class Prefs(ctx: Context) {
    companion object {
        const val NAME = "oakpass"
    }

    private val sp: SharedPreferences = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    private fun s(key: String, def: String = "") = sp.getString(key, def) ?: def
    private fun put(key: String, v: String) = sp.edit().putString(key, v).apply()
    private fun b(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun put(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()

    // --- Sync ------------------------------------------------------------------------------------
    /** Vollständige WebDAV-Adresse des Sync-Ordners. */
    var url: String
        get() = s("url")
        set(v) = put("url", v.trim())
    var user: String
        get() = s("user")
        set(v) = put("user", v.trim())
    /** App-Passwort – verschlüsselt mit dem Android-Schlüsselspeicher. */
    var password: String
        get() = Secrets.open(s("password"))
        set(v) = put("password", Secrets.seal(v))
    /** Basisadresse des Servers (z. B. https://cloud.example.de). */
    var server: String
        get() = s("server")
        set(v) = put("server", v.trim())
    /** Gewählter Ordner relativ zum WebDAV-Stamm (unkodiert). */
    var folder: String
        get() = s("folder")
        set(v) = put("folder", v.trim('/'))
    var syncEncrypt: Boolean
        get() = b("syncEncrypt", false)
        set(v) = put("syncEncrypt", v)
    /** Sync-Passwort (nur auf den Geräten, nie auf dem Server). */
    var syncPassphrase: String
        get() = Secrets.open(s("syncPassphrase"))
        set(v) = put("syncPassphrase", Secrets.seal(v))
    var syncEncryptChanged: Boolean
        get() = b("syncEncryptChanged", false)
        set(v) = put("syncEncryptChanged", v)
    var reuploadFiles: Boolean
        get() = b("reuploadFiles", false)
        set(v) = put("reuploadFiles", v)
    var lastSync: String
        get() = s("lastSync")
        set(v) = put("lastSync", v)
    var uploadedFiles: Set<String>
        get() = sp.getStringSet("uploadedFiles", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("uploadedFiles", v).apply()
    val configured: Boolean get() = url.isNotBlank() && user.isNotBlank() && password.isNotBlank()

    // --- Darstellung -----------------------------------------------------------------------------
    var themeMode: String
        get() = s("themeMode", "system")
        set(v) = put("themeMode", v)
    /** "oak" = OakTrails-Farben, "dynamic" = Farben des Systems (Android 12+). */
    var palette: String
        get() = s("palette", "oak")
        set(v) = put("palette", v)
    var amoled: Boolean
        get() = b("amoled", false)
        set(v) = put("amoled", v)
    /** Sortierung der Kartenliste: name | recent | frequent | added. */
    var sortMode: String
        get() = s("sortMode", "frequent")
        set(v) = put("sortMode", v)
    /** Darstellung der Liste: "cards" (groß) oder "compact". */
    var listStyle: String
        get() = s("listStyle", "cards")
        set(v) = put("listStyle", v)

    // --- Vorzeigen und Sicherheit ------------------------------------------------------------------
    var maxBrightness: Boolean
        get() = b("maxBrightness", true)
        set(v) = put("maxBrightness", v)
    /** Kontaktloses Bezahlen sperren, solange eine Karte angezeigt wird (verhindert versehentliches Bezahlen). */
    var nfcGuard: Boolean
        get() = b("nfcGuard", true)
        set(v) = put("nfcGuard", v)
    var blockScreenshots: Boolean
        get() = b("blockScreenshots", false)
        set(v) = put("blockScreenshots", v)
    var appLock: Boolean
        get() = b("appLock", false)
        set(v) = put("appLock", v)

    // --- Benachrichtigungen und Automatik -----------------------------------------------------------
    var eventReminder: Boolean
        get() = b("eventReminder", true)
        set(v) = put("eventReminder", v)
    /** Vorlauf der Termin-Erinnerung in Minuten. */
    var eventLead: Int
        get() = sp.getInt("eventLead", 120)
        set(v) = sp.edit().putInt("eventLead", v).apply()
    /** Ticket rund um den Termin als stehende Benachrichtigung mit Barcode (Sperrbildschirm). */
    var lockTicket: Boolean
        get() = b("lockTicket", true)
        set(v) = put("lockTicket", v)
    /** Von Hand auf den Sperrbildschirm gelegte Karten. */
    var lockPinned: Set<String>
        get() = sp.getStringSet("lockPinned", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("lockPinned", v).apply()
    var expiryReminder: Boolean
        get() = b("expiryReminder", true)
        set(v) = put("expiryReminder", v)
    var autoArchive: Boolean
        get() = b("autoArchive", true)
        set(v) = put("autoArchive", v)
    var passUpdates: Boolean
        get() = b("passUpdates", true)
        set(v) = put("passUpdates", v)
    var nearby: Boolean
        get() = b("nearby", false)
        set(v) = put("nearby", v)
    /** Laden-Hinweis zeigt den Barcode gleich mit (auch auf dem Sperrbildschirm). */
    var nearbyBarcode: Boolean
        get() = b("nearbyBarcode", true)
        set(v) = put("nearbyBarcode", v)
    /** Neuen Karten ohne Logo automatisch eins geben (nur eindeutige Treffer). */
    var autoLogo: Boolean
        get() = b("autoLogo", true)
        set(v) = put("autoLogo", v)
    /** Die Sanifair-Bons haben ihr gemeinsames Logo schon einmal bekommen. */
    var bonLogoDone: Boolean
        get() = b("bonLogoDone", false)
        set(v) = put("bonLogoDone", v)
    /** Beim Öffnen der App direkt die Karte des Ladens zeigen, in dem man steht. */
    var openNearby: Boolean
        get() = b("openNearby", true)
        set(v) = put("openNearby", v)
    /** Filialen über OpenStreetMap erkennen („Hier in der Nähe“). */
    var storeLookup: Boolean
        get() = b("storeLookup", false)
        set(v) = put("storeLookup", v)
    /** Anzahl der angemeldeten Orte (zum Abmelden). */
    var nearbyCount: Int
        get() = sp.getInt("nearbyCount", 0)
        set(v) = sp.edit().putInt("nearbyCount", v).apply()

    /** Umkreis für „In der Nähe“-Hinweise in Metern. */
    var nearbyRadius: Int
        get() = sp.getInt("nearbyRadius", 50)
        set(v) = sp.edit().putInt("nearbyRadius", v).apply()

    /** Hinweise pausiert bis (Zeitstempel; Long.MAX_VALUE = bis zum Wiedereinschalten). */
    var nearbyPauseUntil: Long
        get() = sp.getLong("nearbyPauseUntil", 0L)
        set(v) = sp.edit().putLong("nearbyPauseUntil", v).apply()

    val nearbyPaused: Boolean get() = now() < nearbyPauseUntil

    /** Fingerabdruck der zuletzt angemeldeten Orte (siehe Nearby.register). */
    var nearbySignature: String
        get() = sp.getString("nearbySignature", "") ?: ""
        set(v) = sp.edit().putString("nearbySignature", v).apply()
    var lastPassCheck: Long
        get() = sp.getLong("lastPassCheck", 0)
        set(v) = sp.edit().putLong("lastPassCheck", v).apply()
    /** Bereits gezeigte Hinweise (Schlüssel mit Zeitpunkt, damit sie nicht doppelt kommen). */
    var notified: Set<String>
        get() = sp.getStringSet("notified", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("notified", v).apply()

    var debugLog: Boolean
        get() = b("debugLog", false)
        set(v) = put("debugLog", v)

    // --- Nutzung (nur lokal, für „häufig benutzt“) ------------------------------------------------------
    fun usage(): Map<String, Usage> = s("usage").split("\n").mapNotNull { line ->
        val p = line.split("|")
        if (p.size < 3) null else p[0] to Usage(p[1].toIntOrNull() ?: 0, p[2].toLongOrNull() ?: 0)
    }.toMap()

    fun recordUse(id: String) {
        val m = usage().toMutableMap()
        val u = m[id] ?: Usage(0, 0)
        m[id] = Usage(u.count + 1, now())
        put("usage", m.entries.joinToString("\n") { "${it.key}|${it.value.count}|${it.value.last}" })
    }

    // --- Widgets -------------------------------------------------------------------------------------
    fun widgetCard(widgetId: Int): String? = sp.getString("widget_$widgetId", null)
    fun setWidgetCard(widgetId: Int, cardId: String?) =
        sp.edit().apply { if (cardId == null) remove("widget_$widgetId") else putString("widget_$widgetId", cardId) }.apply()
}

data class Usage(val count: Int, val last: Long)
