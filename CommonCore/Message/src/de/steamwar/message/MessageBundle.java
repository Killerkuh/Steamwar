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
import net.kyori.adventure.pointer.Pointered;
import net.kyori.adventure.pointer.Pointers;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.time.DateTimeException;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.ResourceBundle;
import java.util.TreeMap;

/**
 * Translated MiniMessage templates of one module, usable on Paper and Velocity.
 * <p>
 * Besides the MiniMessage standard tags every template can use the tags of {@link #COLORS} and {@code <prefix>},
 * which inserts the {@value #PREFIX_KEY} key of the bundle. Values are passed with {@link #arg},
 * {@link #number}, {@link #date} and {@link #choice}.
 * They are not replaced inside of {@code <click>} arguments. For a dynamic command use
 * {@link Placeholder#styling Placeholder.styling}.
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

    /**
     * Number in the format of the language the template is written in. {@code <name>} uses the default format,
     * {@code <name:'0.00'>} a {@link DecimalFormat} pattern.
     */
    public static TagResolver number(String name, Number value) {
        return TagResolver.resolver(name, (arguments, context) -> {
            Locale locale = locale(context);
            String pattern = arguments.hasNext() ? arguments.pop().value() : null;
            // DecimalFormat takes any text as pattern, such as the one of a date
            if (pattern != null && !pattern.contains("0") && !pattern.contains("#")) {
                throw context.newException("Number pattern without digits: " + pattern);
            }
            try {
                NumberFormat format = pattern == null
                        ? NumberFormat.getInstance(locale)
                        : new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(locale));
                return Tag.selfClosingInserting(Component.text(format.format(value)));
            } catch (IllegalArgumentException e) {
                throw context.newException(e.getMessage());
            }
        });
    }

    /**
     * Date or time in the language the template is written in, {@code <name:'dd.MM.yyyy HH:mm'>} with a {@link DateTimeFormatter} pattern.
     * The value needs all fields of the pattern, so convert an {@link java.time.Instant} to a time zone first.
     */
    public static TagResolver date(String name, TemporalAccessor value) {
        return TagResolver.resolver(name, (arguments, context) -> {
            String pattern = arguments.popOr("Date pattern expected").value();
            try {
                return Tag.selfClosingInserting(Component.text(DateTimeFormatter.ofPattern(pattern, locale(context)).format(value)));
            } catch (IllegalArgumentException | DateTimeException e) {
                throw context.newException(e.getMessage());
            }
        });
    }

    /**
     * Text depending on a number, {@code <name:"0#no players|1#one player|2#<count> players">}. The case with the
     * highest limit that is not above the number is used, the lowest one for smaller numbers.
     * Cases can contain tags, but no {@code |}.
     */
    public static TagResolver choice(String name, Number value) {
        return new Choice(name, value);
    }

    // Not a java.text.ChoiceFormat, which rejects tags in the cases on Java 21 and treats apostrophes as quotes
    record Choice(String name, Number value) implements TagResolver {

        @Override
        public Tag resolve(String tag, ArgumentQueue arguments, Context context) {
            if (!has(tag)) return null;
            NavigableMap<Double, String> cases = cases(arguments, context);
            Double limit = cases.floorKey(value.doubleValue());
            return Tag.selfClosingInserting(context.deserialize(cases.get(limit == null ? cases.firstKey() : limit)));
        }

        @Override
        public boolean has(String tag) {
            return tag.equals(name);
        }

        static NavigableMap<Double, String> cases(ArgumentQueue arguments, Context context) {
            NavigableMap<Double, String> cases = new TreeMap<>();
            for (String part : arguments.popOr("Choice pattern expected").value().split("\\|", -1)) {
                String[] limitAndText = part.split("#", 2);
                if (limitAndText.length != 2) throw context.newException("Choice case without limit: " + part);
                try {
                    if (cases.put(Double.valueOf(limitAndText[0]), limitAndText[1]) != null) {
                        throw context.newException("Choice limit used twice: " + part);
                    }
                } catch (NumberFormatException e) {
                    throw context.newException("Choice limit is not a number: " + part);
                }
            }
            return cases;
        }
    }

    public Component parse(String key, Locale locale, TagResolver... placeholders) {
        ResourceBundle bundle = ResourceBundle.getBundle(name, locale, classLoader, NO_FALLBACK);
        TagResolver prefix = TagResolver.resolver("prefix", (arguments, context) ->
                Tag.selfClosingInserting(MINI_MESSAGE.deserialize(bundle.getString(PREFIX_KEY))));
        // Numbers and dates have to match the text, which is English for viewers without a translation
        Locale language = bundle.getLocale().equals(Locale.ROOT) ? Locale.ENGLISH : bundle.getLocale();
        Pointers pointers = Pointers.builder().withStatic(Identity.LOCALE, language).build();
        Pointered target = new Pointered() {
            @Override
            public Pointers pointers() {
                return pointers;
            }
        };
        return MINI_MESSAGE.deserialize(bundle.getString(key), target, TagResolver.resolver(placeholders), prefix);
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

    private static Locale locale(Context context) {
        Pointered target = context.target();
        return target == null ? Locale.ENGLISH : target.getOrDefault(Identity.LOCALE, Locale.ENGLISH);
    }

    private static Locale locale(Audience viewer) {
        return viewer.get(Identity.UUID)
                .map(SteamwarUser::get)
                .map(SteamwarUser::getLocale)
                .orElse(Locale.ENGLISH);
    }
}
