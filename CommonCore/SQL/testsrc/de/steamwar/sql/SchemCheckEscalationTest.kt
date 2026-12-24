/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.sql

import java.sql.Timestamp
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class SchemCheckEscalationTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val now = date(2026, 12, 24)

    @Test
    fun stepsLastOneMonthThreeMonthsAndForever() {
        assertEquals(date(2027, 1, 24), SchemCheckEscalation.stepEnd(1, now))
        assertEquals(date(2027, 3, 24), SchemCheckEscalation.stepEnd(2, now))
        assertEquals(null, SchemCheckEscalation.stepEnd(3, now))
        assertEquals(null, SchemCheckEscalation.stepEnd(4, now))
        assertEquals(date(2027, 2, 28), SchemCheckEscalation.stepEnd(1, date(2027, 1, 31)))
    }

    @Test
    fun stepsResetAfterTwelveMonthsWithoutANewOne() {
        assertEquals(0, count())
        assertEquals(1, count(step(date(2025, 12, 25))))
        assertEquals(0, count(step(date(2025, 12, 24))))
        assertEquals(2, count(step(date(2025, 3, 1)), step(date(2026, 2, 28))))
        assertEquals(1, count(step(date(2025, 2, 28)), step(date(2026, 2, 28))))
        assertEquals(0, count(step(date(2024, 1, 1)), step(date(2024, 2, 1))))
    }

    @Test
    fun punishmentsByCheckersAreNoSteps() {
        val byHand = entry(5, date(2026, 11, 1), date(2027, 11, 1))
        assertEquals(0, count(byHand))
        assertEquals(1, count(step(date(2026, 10, 1)), byHand))
        assertEquals(0, count(step(date(2025, 6, 1)), byHand))
    }

    @Test
    fun liftingStartsAgainAtTheFirstStep() {
        val lift = entry(5, date(2026, 11, 1), date(2026, 11, 1))
        assertEquals(0, count(step(date(2026, 9, 1)), step(date(2026, 10, 1)), lift))
        assertEquals(1, count(step(date(2026, 10, 1)), lift, step(date(2026, 12, 1))))

        val permanent = entry(-1, date(2026, 10, 1), date(2000, 1, 1), true)
        assertEquals(1, count(permanent))
        assertEquals(0, count(permanent, lift))
    }

    private fun count(vararg history: SchemCheckEscalation.Entry) =
        SchemCheckEscalation.countSteps(history.toList(), now)

    private fun step(start: ZonedDateTime) =
        entry(-1, start, start.plusMonths(1))

    private fun entry(punisher: Int, start: ZonedDateTime, end: ZonedDateTime, perma: Boolean = false) =
        SchemCheckEscalation.Entry(punisher, Timestamp.from(start.toInstant()), Timestamp.from(end.toInstant()), perma)

    private fun date(year: Int, month: Int, day: Int) =
        ZonedDateTime.of(year, month, day, 12, 0, 0, 0, berlin)
}
