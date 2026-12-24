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
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.io.IOException;
import java.io.InputStream;
import java.util.PropertyResourceBundle;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.*;

/**
 * Checks the .properties files of a {@link MessageBundle}, to be called from a test of the module they belong to
 */
public final class MessageBundleAssertions {

    private MessageBundleAssertions() {
    }

    /**
     * Asserts that all templates are valid MiniMessage and that translations only contain keys of the
     * base file and use the same placeholders
     */
    public static void assertValid(String name, ClassLoader classLoader, String... translations) throws IOException {
        PropertyResourceBundle base = load(name, classLoader);
        base.keySet().forEach(key -> placeholders(name, base, key));

        for (String translation : translations) {
            String translatedName = name + "_" + translation;
            PropertyResourceBundle translated = load(translatedName, classLoader);
            for (String key : translated.keySet()) {
                assertTrue(translatedName + ": " + key + " is missing in the base file", base.containsKey(key));
                assertEquals(translatedName + ": " + key + " uses other placeholders than the base file",
                        placeholders(name, base, key), placeholders(translatedName, translated, key));
            }
        }
    }

    private static PropertyResourceBundle load(String name, ClassLoader classLoader) throws IOException {
        String file = name.replace('.', '/') + ".properties";
        try (InputStream stream = classLoader.getResourceAsStream(file)) {
            assertNotNull(file + " not found", stream);
            return new PropertyResourceBundle(stream);
        }
    }

    private static Set<String> placeholders(String name, PropertyResourceBundle bundle, String key) {
        TagResolver known = TagResolver.resolver(TagResolver.standard(), MessageBundle.COLORS);
        Set<String> placeholders = new TreeSet<>();
        TagResolver recorder = new TagResolver() {
            @Override
            public Tag resolve(String tag, ArgumentQueue arguments, Context context) {
                if (!has(tag)) return null;
                placeholders.add(tag);
                return Tag.selfClosingInserting(Component.empty());
            }

            @Override
            public boolean has(String tag) {
                return !known.has(tag);
            }
        };

        String template = bundle.getString(key);
        try {
            Component message = MiniMessage.builder().tags(TagResolver.resolver(known, recorder)).build().deserialize(template);
            // MiniMessage keeps tags it can't make sense of as text
            assertFalse(name + ": " + key + " contains a broken tag: " + template, PlainTextComponentSerializer.plainText().serialize(message).contains("<"));
        } catch (RuntimeException e) {
            throw new AssertionError(name + ": " + key + " is not valid MiniMessage: " + template, e);
        }
        return placeholders;
    }
}
