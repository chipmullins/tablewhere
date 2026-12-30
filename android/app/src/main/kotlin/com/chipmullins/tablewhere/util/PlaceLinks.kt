package com.chipmullins.tablewhere.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.group.GroupService
import java.time.Instant

/** Call, directions, menus, sharing and calendar (PlaceLinks.swift, CalendarExport.swift). */
object PlaceLinks {
    fun call(context: Context, place: Place) {
        val phone = place.phoneNumber ?: return
        dial(context, phone)
    }

    /** The dialer with the number filled in (nothing is called until they tap). */
    fun dial(context: Context, phone: String) {
        start(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' })))
    }

    /** Google Maps navigation if installed, else any maps app. */
    fun directions(context: Context, place: Place) {
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${place.latitude},${place.longitude}"))
        if (!start(context, nav, quiet = true)) {
            val label = Uri.encode(place.name)
            start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:${place.latitude},${place.longitude}?q=${place.latitude},${place.longitude}($label)")))
        }
    }

    /** Website or menu in a Custom Tab (in-app browser). */
    fun open(context: Context, url: String) {
        val tab = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(CustomTabColorSchemeParams.Builder().setToolbarColor(0xFFF7F4EE.toInt()).build())
            .setShowTitle(true).build()
        try { tab.launchUrl(context, Uri.parse(url)) } catch (e: ActivityNotFoundException) { start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    /** "Let's get Sora Ramen" with a map link, through the Sharesheet. */
    /** An Apple Maps link that opens on any phone (and in a browser). */
    fun mapLink(place: Place): String = "https://maps.apple.com/?q=${Uri.encode(place.name)}&ll=${place.latitude},${place.longitude}"

    fun sharePick(context: Context, place: Place) {
        val map = mapLink(place)
        share(context, "Let’s eat at ${place.name}!\n${place.address ?: ""}\n$map".replace("\n\n", "\n"))
    }

    /** The plan's join link (opens the app for Android and iPhone friends, the web page for everyone else). */
    fun shareInvite(context: Context, sessionId: String, title: String, code: String) {
        share(context, "$title: vote with us on Tablewhere\n${GroupService.link(sessionId)}\nOr join with code ${com.chipmullins.tablewhere.core.JoinCode.display(code)}")
    }

    /** "Send everyone the plan" (GroupLobbyView.planText): where, when, the note, and the plan page. */
    fun sharePlan(context: Context, session: com.chipmullins.tablewhere.core.GroupSession) {
        val w = session.winner ?: return
        var text = "${session.title}: we’re going to ${w.name}"
        session.meetTime?.let { text += " ${com.chipmullins.tablewhere.core.MeetTimes.phrase(it)}" }
        session.trimmedNote?.let { text += ".\nNote: $it" }
        text += ".\n${if (session.rsvpOpen()) "Let me know if you’re in" else "Details & directions"}: ${GroupService.link(session.id)}"
        share(context, text)
    }

    // Potlucks (PotluckView.swift)

    /** "Christmas dinner: potluck Sat at 6:00 PM at 12 Elm St. Still needed: … Claim a dish: <link>" */
    fun potluckPlanText(session: com.chipmullins.tablewhere.core.GroupSession, stillNeeded: List<String>): String {
        var text = "${session.title}: potluck"
        session.meetTime?.let { text += " ${com.chipmullins.tablewhere.core.MeetTimes.phrase(it)}" }
        session.trimmedAddress?.let { text += " at $it" }
        text += "."
        if (stillNeeded.isNotEmpty()) {
            text += "\nStill needed: ${stillNeeded.take(6).joinToString(", ")}${if (stillNeeded.size > 6) " + ${stillNeeded.size - 6} more" else ""}."
        }
        session.trimmedNote?.let { text += "\nNote: $it" }
        text += "\nClaim a dish: ${GroupService.link(session.id)}"
        return text
    }

    /** The potluck's invite: claim what you're bringing, no app needed. */
    fun sharePotluckInvite(context: Context, session: com.chipmullins.tablewhere.core.GroupSession) {
        share(context, "${session.title}: claim what you’re bringing on Tablewhere\n${GroupService.link(session.id)}\nOr join with code ${com.chipmullins.tablewhere.core.JoinCode.display(session.joinCode)}")
    }

    /** Directions to an address as typed. */
    fun directionsTo(context: Context, address: String) {
        val q = Uri.encode(address)
        if (!start(context, Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")), quiet = true)) {
            start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")))
        }
    }

    /** A potluck in the calendar, with what you're bringing in the notes. */
    fun addPotluckToCalendar(context: Context, session: com.chipmullins.tablewhere.core.GroupSession, meet: Instant, bringing: List<String>) {
        val notes = buildList {
            if (bringing.isNotEmpty()) add("You’re bringing: ${bringing.joinToString(", ")}")
            session.trimmedNote?.let { add(it) }
            add(GroupService.link(session.id))
        }.joinToString("\n")
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, "${session.title} (potluck)")
            .putExtra(CalendarContract.Events.EVENT_LOCATION, session.trimmedAddress ?: "")
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, meet.toEpochMilli())
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, meet.toEpochMilli() + 3 * 3600_000)
            .putExtra(CalendarContract.Events.DESCRIPTION, notes)
        start(context, i)
    }

    fun share(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        start(context, Intent.createChooser(send, null))
    }

    /** Calendar insert intent (iOS: EventKit "Add to Calendar"). */
    fun addToCalendar(context: Context, title: String, place: Place, meet: Instant, note: String?) {
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, "$title · ${place.name}")
            .putExtra(CalendarContract.Events.EVENT_LOCATION, place.address ?: place.name)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, meet.toEpochMilli())
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, meet.toEpochMilli() + 90 * 60_000)
            .putExtra(CalendarContract.Events.DESCRIPTION, note ?: "")
        start(context, i)
    }

    private fun start(context: Context, intent: Intent, quiet: Boolean = false): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: ActivityNotFoundException) {
        if (!quiet) android.widget.Toast.makeText(context, "No app can open that.", android.widget.Toast.LENGTH_SHORT).show()
        false
    }
}
