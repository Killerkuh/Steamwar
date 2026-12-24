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
import net.minecraft.world.level.block.entity.CommandBlockEntity;

// Set in place on load, so the command and the other block entity data stay
@Mixin(CommandBlockEntity.class)
public abstract class CommandBlockEntityMixin {
    @Shadow
    @Accessible
    private boolean powered;

    @Shadow
    @Accessible
    private boolean auto;

    @Shadow
    @Accessible
    private boolean conditionMet;
}
