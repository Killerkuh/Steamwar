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


package de.steamwar.misslewars;

import org.junit.Test;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

import static org.junit.Assert.*;

public class MessagesTest {

    @Test
    public void germanMessagesMatchTheEnglishOnes() {
        ResourceBundle english = ResourceBundle.getBundle("MissileWars", Locale.ROOT);
        ResourceBundle german = ResourceBundle.getBundle("MissileWars", Locale.GERMAN);
        assertEquals("Eure", german.getString("ROCKET_READY").substring(2, 6));

        for (String key : german.keySet()) {
            assertTrue(key + " is missing in the base file", english.containsKey(key));
            assertEquals(key, new MessageFormat(english.getString(key)).getFormatsByArgumentIndex().length, new MessageFormat(german.getString(key)).getFormatsByArgumentIndex().length);
        }
    }
}
