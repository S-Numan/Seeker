package data.hullmods

import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CargoAPI
import com.fs.starfarer.api.combat.ShipHullSpecAPI
import com.fs.starfarer.api.combat.ShipVariantAPI
import data.scripts.ReflectionUtilsSafe.safeInvoke
import org.magiclib.util.reflection.boxed.BoxedRefitTab

internal object SKR_BoxedRefitTab {
    private const val METHOD_SET_FLEET_MEMBER = "setFleetMember"
    private const val METHOD_SET_FORCE_SET_MEMBER_NEXT_CALL = "setForceSetMemberNextCall"
    private const val METHOD_GET_DESIGN_DISPLAY = "getDesignDisplay"
    private const val METHOD_GET_PLUGIN = "getPlugin"
    private const val METHOD_GET_CARGO = "getCargo"
    private const val METHOD_CLEAR_SLOT = "clearSlot"
    private const val METHOD_CLEAR_FIGHTER_SLOT = "clearFighterSlot"

    private fun refitTabFor(variant: ShipVariantAPI): BoxedRefitTab? =
        runCatching {
            val tab = BoxedRefitTab.get() ?: return@runCatching null
            if (tab.getCurrentVariant() === variant) tab else null
        }.getOrNull()

    @JvmStatic
    fun trySwapHullInRefit(variant: ShipVariantAPI, hull: ShipHullSpecAPI, forceClearSlotIds: Collection<String>): Boolean {
        val tab = refitTabFor(variant) ?: return false
        return try {
            setCurrentShipHullSpec(tab, hull, forceClearSlotIds)
        } catch (t: Throwable) {
            Global.getLogger(SKR_BoxedRefitTab::class.java).error("Refit hull swap failed", t)
            false
        }
    }

    fun setCurrentShipHullSpec(
        refitTab: BoxedRefitTab,
        hull: ShipHullSpecAPI,
        forceClearSlotIds: Collection<String> = emptyList()
    ): Boolean {
        val variant = refitTab.getCurrentVariant() ?: return false
        refitTab.getCurrentMember() ?: return false
        if (variant.hullSpec.hullId == hull.hullId) return false

        removeOrphanedItems(refitTab, variant, hull, forceClearSlotIds)
        variant.setHullSpecAPI(hull)
        return rebuildForCurrentHullSpec(refitTab)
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

    private fun removeOrphanedItems(
        refitTab: BoxedRefitTab,
        variant: ShipVariantAPI,
        newHull: ShipHullSpecAPI,
        forceClearSlotIds: Collection<String>
    ) {
        val currentHull = variant.hullSpec

        for (slot in currentHull.allWeaponSlotsCopy) {
            // Built-in and decorative weapons never came from cargo, so they must not go back to it.
            if (slot.isBuiltIn || slot.isDecorative) {
                variant.clearSlot(slot.id)
                continue
            }
            if (newHull.getWeaponSlotAPI(slot.id) != null && slot.id !in forceClearSlotIds) continue // Same slot id exists and isn't forced, skip.

            refitTab.shipDisplay.safeInvoke(METHOD_CLEAR_SLOT, slot, variant)
            if (variant.getWeaponId(slot.id) != null) variant.clearSlot(slot.id) // If it for some reason isn't removed yet, make sure it is now.
        }

        val bays = newHull.fighterBays
        for (index in variant.wings.indices) {
            if (variant.getWingId(index).isNullOrEmpty()) continue // no wing here, no change
            if (currentHull.isBuiltInWing(index)) continue // old built-in wing, never in cargo
            if (index < bays && !newHull.isBuiltInWing(index)) continue // bay stays a normal bay, wing stays

            refitTab.shipDisplay.safeInvoke(METHOD_CLEAR_FIGHTER_SLOT, index, variant)
            if (!variant.getWingId(index).isNullOrEmpty()) variant.setWingId(index, "") // If it for some reason isn't removed yet, make sure it is now.
        }
    }

    /** The cargo the refit screen takes weapons/wings from and returns them to. */
    private fun getRefitCargo(refitTab: BoxedRefitTab): CargoAPI? =
        runCatching {
            refitTab.getCoreUI()?.safeInvoke(METHOD_GET_PLUGIN)?.safeInvoke(METHOD_GET_CARGO) as? CargoAPI
        }.getOrNull()
}