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
package de.steamwar.slopstone.mixin;

import de.steamwar.mixin.Accessible;
import de.steamwar.mixin.Mixin;
import de.steamwar.mixin.Shadow;
import net.minecraft.world.level.gameevent.vibrations.VibrationInfo;
import net.minecraft.world.level.gameevent.vibrations.VibrationSelector;
import org.apache.commons.lang3.tuple.Pair;

import java.util.Optional;

// The selector's candidate and its tick, which snapshots capture
@Mixin(VibrationSelector.class)
public abstract class VibrationSelectorMixin {
    @Shadow
    @Accessible
    private Optional<Pair<VibrationInfo, Long>> currentVibrationData;
}
