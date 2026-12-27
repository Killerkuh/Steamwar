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

import de.steamwar.sql.SteamwarUser;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Translated MiniMessage templates of one module, usable on Paper and Velocity.
 * <p>
 * Besides the MiniMessage standard tags every template can use the tags of {@link #COLORS} and {@code <prefix>},
 * which inserts the {@value #PREFIX_KEY} key of the bundle. Values are passed with {@link #arg}.
 * They are not replaced inside of {@code <click>} arguments. For a dynamic command use
 * {@link net.kyori.adventure.text.minimessage.tag.resolver.Placeholder#styling Placeholder.styling}.
 */
public class MessageBundle {

    static final String PREFIX_KEY = "PREFIX";

    /**
     * {@code <primary>} for normal text, {@code <accent>} for highlighted values, {@code <muted>} for punctuation,
     * {@code <success>} and {@code <error>}
     */
    static final TagResolver COLORS = TagResolver.resolver(
            TagResolver.resolver("primary", Tag.styling(NamedTextColor.GRAY)),
            TagResolver.resolver("accent", Tag.styling(NamedTextColor.YELLOW)),
            TagResolver.resolver("muted", Tag.styling(NamedTextColor.DARK_GRAY)),
            TagResolver.resolver("success", Tag.styling(NamedTextColor.GREEN)),
            TagResolver.resolver("error", Tag.styling(NamedTextColor.RED))
    );

    private static final MiniMessage MINI_MESSAGE = MiniMessage.builder()
            .tags(TagResolver.resolver(TagResolver.standard(), COLORS))
            .build();

    // Without a translation the English base file is used, not the one for the default locale of the server
    private static final ResourceBundle.Control NO_FALLBACK = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private final String name;
    private final ClassLoader classLoader;

    public MessageBundle(String name, ClassLoader classLoader) {
        this.name = name;
        this.classLoader = classLoader;
    }

    /**
     * Value for the tag {@code <name>}. Components keep their style, everything else is inserted as plain text,
     * so tags in player names have no effect.
     */
    public static TagResolver arg(String name, Object value) {
        if (value instanceof ComponentLike component) {
            return Placeholder.component(name, component);
        }
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    public Component parse(String key, Locale locale, TagResolver... placeholders) {
        ResourceBundle bundle = ResourceBundle.getBundle(name, locale, classLoader, NO_FALLBACK);
        TagResolver prefix = TagResolver.resolver("prefix", (arguments, context) ->
                Tag.selfClosingInserting(MINI_MESSAGE.deserialize(bundle.getString(PREFIX_KEY))));
        return MINI_MESSAGE.deserialize(bundle.getString(key), TagResolver.resolver(placeholders), prefix);
    }

    public Component parse(String key, Audience viewer, TagResolver... placeholders) {
        return parse(key, locale(viewer), placeholders);
    }

    /**
     * Sends a chat message to every member of the audience in their own language
     */
    public void send(String key, Audience audience, TagResolver... placeholders) {
        audience.forEachAudience(viewer -> viewer.sendMessage(parse(key, viewer, placeholders)));
    }

    /**
     * Shows an actionbar to every member of the audience in their own language
     */
    public void sendActionBar(String key, Audience audience, TagResolver... placeholders) {
        audience.forEachAudience(viewer -> viewer.sendActionBar(parse(key, viewer, placeholders)));
    }

    private static Locale locale(Audience viewer) {
        return viewer.get(Identity.UUID)
                .map(SteamwarUser::get)
                .map(SteamwarUser::getLocale)
                .orElse(Locale.ENGLISH);
    }
}
