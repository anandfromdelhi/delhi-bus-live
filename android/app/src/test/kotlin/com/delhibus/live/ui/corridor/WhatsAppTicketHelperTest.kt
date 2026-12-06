package com.delhibus.live.ui.corridor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsAppTicketHelperTest {

    @Test
    fun buildWhatsAppTicketUrl_targetsOfficialDtcNumberWithEncodedGreeting() {
        assertEquals(
            "https://wa.me/918744073223?text=Hi",
            buildWhatsAppTicketUrl(),
        )
        assertEquals(
            "https://wa.me/918744073223?text=Book%20Ticket",
            buildWhatsAppTicketUrl("Book Ticket"),
        )
    }

    @Test
    fun formatTicketRouteBadge_andSummary_handleFullAndPartialTripInfo() {
        val full = TicketTripInfo(
            routeNumber = "502",
            isAc = true,
            originName = "AIIMS",
            destinationName = "Kashmere Gate",
        )
        assertEquals("Route 502 • AC", formatTicketRouteBadge(full))
        assertEquals("Route 502 • AC • AIIMS → Kashmere Gate", formatTicketHelperSummary(full))

        val routeUnknown = TicketTripInfo(
            routeNumber = null,
            isAc = null,
            originName = "AIIMS",
            destinationName = "Nehru Place",
        )
        assertNull(formatTicketRouteBadge(routeUnknown))
        assertEquals("AIIMS → Nehru Place", formatTicketHelperSummary(routeUnknown))
    }
}
