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

package de.steamwar.message;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import static de.steamwar.message.MessageBundle.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class MessageBundleTest {

    private final MessageBundle messages = new MessageBundle("Valid", getClass().getClassLoader());

    @Test
    public void insertsPrefixWithoutColoringTheText() {
        assertEquals(
                MiniMessage.miniMessage().deserialize("<yellow>Test</yellow> <gray>Hello <yellow>Lixfel").compact(),
                messages.parse("GREETING", Locale.ENGLISH, arg("player", "Lixfel")).compact()
        );
    }

    @Test
    public void insertsOnlyComponentsWithStyle() {
        assertEquals("Test Hello <red>Evil", plain(messages.parse("GREETING", Locale.ENGLISH, arg("player", "<red>Evil"))));
        assertEquals(
                MiniMessage.miniMessage().deserialize("<yellow>Test</yellow> <gray>Hello <red>Lixfel").compact(),
                messages.parse("GREETING", Locale.ENGLISH, arg("player", Component.text("Lixfel", NamedTextColor.RED))).compact()
        );
    }

    @Test
    public void usesBaseFileInsteadOfDefaultLocale() {
        Locale defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
        try {
            assertEquals("Test Hello ", plain(messages.parse("GREETING", Locale.ENGLISH, arg("player", ""))));
            assertEquals("Test Hallo ", plain(messages.parse("GREETING", Locale.GERMANY, arg("player", ""))));
        } finally {
            Locale.setDefault(defaultLocale);
        }
    }

    @Test
    public void formatsInTheLanguageOfTheText() {
        assertEquals("1,234.5 1234.50", plain(messages.parse("PRICE", Locale.ENGLISH, number("price", 1234.5))));
        assertEquals("1.234,5 1234,50", plain(messages.parse("PRICE", Locale.GERMAN, number("price", 1234.5))));
        assertEquals("1,234.5 1234.50", plain(messages.parse("PRICE", Locale.forLanguageTag("ar-SA"), number("price", 1234.5))));
        assertEquals("3. March 2026", plain(messages.parse("DATE", Locale.ENGLISH, date("date", LocalDate.of(2026, 3, 3)))));
        assertEquals("3. M\u00e4rz 2026", plain(messages.parse("DATE", Locale.GERMAN, date("date", LocalDate.of(2026, 3, 3)))));
    }

    @Test
    public void choosesTextByNumber() {
        assertEquals("nobody", players(-1));
        assertEquals("it's one player", players(1));
        assertEquals("1.234 players", players(1234));
    }

    private String players(int count) {
        return plain(messages.parse("PLAYERS", Locale.GERMAN, choice("players", count), number("price", count)));
    }

    @Test
    public void assertionsFindBrokenTemplates() throws IOException {
        assertValid("de");
        assertInvalid("legacy", "contains a legacy");
        assertInvalid("tag", "unknown or broken tag");
        assertInvalid("placeholder", "uses other placeholders");
        assertInvalid("key", "missing in the base file");
        assertInvalid("number", "unknown or broken tag");
        assertInvalid("date", "unknown or broken tag");
        assertInvalid("choice", "unknown or broken tag");
        assertInvalid("limit", "unknown or broken tag");
        assertInvalid("argument", "unknown or broken tag");
    }

    private void assertInvalid(String translation, String expectedError) {
        String error = assertThrows(translation, AssertionError.class, () -> assertValid(translation)).getMessage();
        assertTrue(error, error.contains(expectedError));
    }

    private void assertValid(String translation) throws IOException {
        MessageBundleAssertions.assertValid("Valid", getClass().getClassLoader(), List.of(
                arg("player", "Test"), number("price", 1), date("date", LocalDate.EPOCH), choice("players", 0)
        ), translation);
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
