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

package de.steamwar.bausystem.features.shipyard.hull;

import org.junit.Test;

import java.util.Optional;
import java.util.Random;

import static org.junit.Assert.*;

public class BlueprintTest {

    @Test
    public void codeRestoresTheBlueprint() {
        Random random = new Random(1);
        for (int i = 0; i < 1000; i++) {
            Blueprint blueprint = Blueprint.random(random);
            assertEquals(Optional.of(blueprint), Blueprint.fromCode(blueprint.toCode()));
            assertEquals(Optional.of(blueprint), Blueprint.fromCode(blueprint.toCode().toLowerCase()));
        }
    }

    @Test
    public void limitsFitIntoTheCode() {
        for (HullShape shape : HullShape.values()) {
            for (Palette palette : Palette.values()) {
                for (Paint paint : Paint.values()) {
                    Blueprint blueprint = new Blueprint(shape, palette, paint, Blueprint.MAX_SIZE, Blueprint.MAX_SIZE, Blueprint.MAX_SIZE, Blueprint.MAX_FORM, Blueprint.MAX_FORM, Blueprint.MAX_VARIATION);
                    assertEquals(Optional.of(blueprint), Blueprint.fromCode(blueprint.toCode()));
                }
            }
        }
    }

    @Test
    public void mostMistypedCodesAreRejected() {
        Random random = new Random(2);
        int accepted = 0;
        int checked = 0;
        for (int i = 0; i < 500; i++) {
            String code = Blueprint.random(random).toCode();
            for (int position = 0; position < code.length(); position++) {
                char replacement = code.charAt(position) == 'A' ? 'B' : 'A';
                String mistyped = code.substring(0, position) + replacement + code.substring(position + 1);
                if (Blueprint.fromCode(mistyped).isPresent()) accepted++;
                checked++;
            }
        }
        assertTrue(accepted + " of " + checked, accepted < checked * 0.05);
    }

    @Test
    public void garbageIsRejected() {
        assertEquals(Optional.empty(), Blueprint.fromCode(""));
        assertEquals(Optional.empty(), Blueprint.fromCode("ABC"));
        assertEquals(Optional.empty(), Blueprint.fromCode("!!!!!!!"));
        assertEquals(Optional.empty(), Blueprint.fromCode("0123456789"));
    }
}
