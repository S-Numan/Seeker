package data.scripts.util

import com.fs.starfarer.api.Global
import com.fs.starfarer.api.combat.ShipAPI
import com.fs.starfarer.api.combat.ShipHullSpecAPI
import com.fs.starfarer.api.combat.ShipVariantAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import com.fs.starfarer.api.impl.campaign.plog.PlaythroughLog
import com.fs.starfarer.api.impl.campaign.plog.SModRecord
import data.scripts.ReflectionUtilsSafe.safeInvoke
import org.magiclib.util.api.createFleetMember
import org.magiclib.util.reflection.boxed.BoxedRefitTab

internal object SKR_RefitTabHullSwitcher {
    private const val METHOD_SET_FLEET_MEMBER = "setFleetMember"
    private const val METHOD_SET_FORCE_SET_MEMBER_NEXT_CALL = "setForceSetMemberNextCall"
    private const val METHOD_GET_DESIGN_DISPLAY = "getDesignDisplay"
    private const val METHOD_CLEAR_SLOT = "clearSlot"
    private const val METHOD_CLEAR_FIGHTER_SLOT = "clearFighterSlot"
    private const val METHOD_GET_SHIP = "getShip"

    // Wouldn't it have been easier to strip everything to cargo, then re-add them via the CoreAutoFit plugin instead of complicatedly detecting and removing only what needs to be removed?
    // Hmm ... wish I had that thought earlier, too late now. - Numan

    @JvmStatic
    fun swapHull(variant: ShipVariantAPI, hull: ShipHullSpecAPI) {
        val swapped = refitTabFor(variant)?.let { tab ->
            runCatching { setCurrentShipHullSpec(tab, hull) }
                .onFailure { Global.getLogger(SKR_RefitTabHullSwitcher::class.java).error("Refit hull swap failed", it) }
                .getOrDefault(false)
        } ?: false
        if (swapped) return

        for (slot in variant.hullSpec.allWeaponSlotsCopy) {
            if (slot.isBuiltIn || slot.isDecorative || hull.getWeaponSlotAPI(slot.id) == null) variant.clearSlot(slot.id)
        }
        val oldHull = variant.hullSpec
        variant.setHullSpecAPI(hull)
        dropStaleBuiltInMods(variant, oldHull)
    }

    private fun refitTabFor(variant: ShipVariantAPI): BoxedRefitTab? =
        BoxedRefitTab.get()?.takeIf { it.getCurrentVariant() === variant }

    private fun dropStaleBuiltInMods(variant: ShipVariantAPI, oldHull: ShipHullSpecAPI) {
        for (modId in oldHull.builtInMods) {
            if (!variant.hullSpec.isBuiltInMod(modId)) variant.removeMod(modId)
        }
    }

    private fun removeInapplicableMods(refitTab: BoxedRefitTab, variant: ShipVariantAPI) {
        val ship = refitTab.shipDisplay.safeInvoke(METHOD_GET_SHIP) as? ShipAPI ?: return
        val removedSMods = mutableListOf<String>()
        var removedAny = false

        for (modId in variant.hullMods.toList()) {
            if (variant.hullSpec.isBuiltInMod(modId)) continue // built-ins can't be removed, and they're what the others conflict with
            val effect = Global.getSettings().getHullModSpec(modId)?.effect ?: continue
            if (effect.isApplicableToShip(ship)) continue

            if (modId in variant.sMods) removedSMods += modId
            variant.removePermaMod(modId)
            variant.removeMod(modId)
            removedAny = true
        }

        val member = refitTab.getCurrentMember()
        if (removedSMods.isNotEmpty() && member != null) refundSModsAsBonusXp(member, removedSMods)
        if (removedAny) refitTab.syncWithCurrentVariant()
    }


    /**
     * Refunds removed S-mods as bonus XP, accounting for any bonus XP already gained on installation.
     */
    private fun refundSModsAsBonusXp(member: FleetMemberAPI, removedSMods: List<String>) {
        val records = PlaythroughLog.getInstance().sModsInstalled
        val used = mutableListOf<SModRecord>()
        var points = 0f
        var alreadyGained = 0f

        for (record in records) {
            if (record.member !== member) continue
            if (record.sMods.none { it in removedSMods }) continue
            points += record.spSpent
            alreadyGained += record.bonusXPFractionGained * record.spSpent
            used += record
        }
        if (points <= 0f) return

        records.removeAll(used)
        val fraction = 1f - alreadyGained / points
        if (fraction <= 0f) return

        val stats = Global.getSector()?.playerStats ?: return
        stats.setOnlyAddBonusXPDoNotSpendStoryPoints(true)
        try {
            stats.spendStoryPoints(Math.round(points), true, null, true, fraction, null)
        } finally {
            stats.setOnlyAddBonusXPDoNotSpendStoryPoints(false)
        }
    }

    private fun setCurrentShipHullSpec(refitTab: BoxedRefitTab, hull: ShipHullSpecAPI): Boolean {
        val variant = refitTab.getCurrentVariant() ?: return false
        refitTab.getCurrentMember() ?: return false
        if (variant.hullSpec.hullId == hull.hullId) return false

        val oldHull = variant.hullSpec
        removeOrphanedItems(refitTab, variant, hull)
        variant.setHullSpecAPI(hull)
        dropStaleBuiltInMods(variant, oldHull)
        val rebuilt = rebuildForCurrentHullSpec(refitTab)
        if (rebuilt) removeInapplicableMods(refitTab, variant)
        return rebuilt
    }

    private fun rebuildForCurrentHullSpec(refitTab: BoxedRefitTab): Boolean {
        val variant = refitTab.getCurrentVariant() ?: return false
        val member = refitTab.getCurrentMember() ?: return false

        refitTab.saveCurrentVariant()
        refitTab.syncWithCurrentVariant()

        // Force the ship display to rebuild even though it's the same member
        refitTab.refitPanel.safeInvoke(METHOD_SET_FORCE_SET_MEMBER_NEXT_CALL, true)
        try {
            // Rebuild preview ship and slot/module buttons, using the in-progress variant as-is
            refitTab.shipDisplay.safeInvoke(METHOD_SET_FLEET_MEMBER, member, variant)
            // Refresh the name labels/buttons panel so it shows the new hull
            (refitTab.refitPanel.safeInvoke(METHOD_GET_DESIGN_DISPLAY))?.safeInvoke(METHOD_SET_FLEET_MEMBER, member)
        } finally {
            // Always reset the flag, even if a call above throws
            refitTab.refitPanel.safeInvoke(METHOD_SET_FORCE_SET_MEMBER_NEXT_CALL, false)
        }
        refitTab.syncWithCurrentVariant()
        refitTab.setEditedSinceSave(false)
        return true
    }

    /**
     * The number of fighter bays the variant will really have on [newHull]. Most important when hull-mods dictate the wing count rather than the hull.
     *
     * Simulated on a newly created fleet member from the clone of the variant.
     */
    private fun baysWithHull(variant: ShipVariantAPI, newHull: ShipHullSpecAPI): Int =
        try {
            val oldHull = variant.hullSpec
            val simulated = variant.clone()
            simulated.setHullSpecAPI(newHull)
            dropStaleBuiltInMods(simulated, oldHull)
            val member = simulated.createFleetMember()
            member.updateStats()
            member.numFlightDecks
        } catch (t: Throwable) {
            Global.getLogger(SKR_RefitTabHullSwitcher::class.java).error("Could not compute fighter bays", t)
            newHull.fighterBays
        }

    private fun removeOrphanedItems(refitTab: BoxedRefitTab, variant: ShipVariantAPI, newHull: ShipHullSpecAPI) {
        val currentHull = variant.hullSpec

        for (slot in currentHull.allWeaponSlotsCopy) {
            // Built-in and decorative weapons never came from cargo, so they must not go back to it.
            if (slot.isBuiltIn || slot.isDecorative) {
                variant.clearSlot(slot.id)
                continue
            }
            if (newHull.getWeaponSlotAPI(slot.id) != null) continue // Same slot id exists, skip.

            refitTab.shipDisplay.safeInvoke(METHOD_CLEAR_SLOT, slot, variant)
            if (variant.getWeaponId(slot.id) != null) variant.clearSlot(slot.id) // If it for some reason isn't removed yet, make sure it is now.
        }

        val bays = baysWithHull(variant, newHull) // previously: newHull.fighterBays
        for (index in variant.wings.indices) {
            if (variant.getWingId(index).isNullOrEmpty()) continue // no wing here, no change
            if (currentHull.isBuiltInWing(index)) continue // old built-in wing, never in cargo
            if (index < bays && !newHull.isBuiltInWing(index)) continue // bay stays a normal bay, wing stays

            refitTab.shipDisplay.safeInvoke(METHOD_CLEAR_FIGHTER_SLOT, index, variant)
            if (!variant.getWingId(index).isNullOrEmpty()) variant.setWingId(index, "") // If it for some reason isn't removed yet, make sure it is now.
        }
    }
}