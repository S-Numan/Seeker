package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import org.magiclib.util.reflection.boxed.BoxedRefitTab;

/**
 * Switches between the eight Siegfried hull skins (SKR_siegfried_xyz), each letter of 'xyz' being either a or b.
 * @author Tartiflette / S-Numan
 */
public class SKR_siegfriedLoadout extends BaseHullMod{

    private static final String BASE_HULL = "SKR_siegfried";
    private static final String PREFIX = BASE_HULL + "_";

    // Avoid switching hull again while the refit tab rebuilds itself after a hull swap
    private static boolean swappingHull = false;

    /** (0 core, 1 system, 2 loadout)
     * <p>
     * e.g. an input of (1, 'b') would be SKR_siegfried_xbx
     * */
    private static String selector(int position, char letter) {
        char[] code = {'x', 'x', 'x'};
        code[position] = letter;
        return PREFIX + new String(code);
    }

    private static void addSelectors(ShipVariantAPI variant, String code) {
        for (int i = 0; i < 3; i++) variant.addMod(selector(i, code.charAt(i)));
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // Avoid switching hull again while the refit tab rebuilds itself after a hull swap
        if (swappingHull) return;

        ShipVariantAPI variant = stats.getVariant();
        String hullId = variant.getHullSpec().getHullId();

        // Find the first selector hullmod that is gone, and find how many are still there
        int present = 0;
        int missing = -1;
        for (int i = 0; i < 3; i++) {
            if (variant.getHullMods().contains(selector(i, 'a')) || variant.getHullMods().contains(selector(i, 'b'))) {
                present++;
            } else if (missing < 0) {
                missing = i;
            }
        }

        if (present == 3) return; // No changes? Then do nothing.

        if (present == 0) {
            // This happens during Initial setup, or if the variant is stripped.
            if (hullId.equals(BASE_HULL)) {
                addSelectors(variant, "aaa");
                variant.setHullSpecAPI(Global.getSettings().getHullSpec(PREFIX + "aaa"));
            } else {
                addSelectors(variant, hullId.substring(PREFIX.length()));
            }
            return;
        }

        // Past this point, a selector hull-mod was removed
        variant.clearHullMods();

        char[] code = hullId.substring(PREFIX.length()).toCharArray();
        code[missing] = code[missing] == 'a' ? 'b' : 'a';
        String newCode = new String(code);

        if (missing == 0) { // Core switch?
            //remove ITU, as they conflict.
            removeModRefundingStoryPoint(variant, "targetingunit");
            removeModRefundingStoryPoint(variant, "dedicated_targeting_core");
        }
        addSelectors(variant, newCode);

        ShipHullSpecAPI newHull = Global.getSettings().getHullSpec(PREFIX + newCode);
        swappingHull = true;
        try {
            SKR_BoxedRefitTab.swapHull(variant, newHull);
        } finally {
            swappingHull = false;
        }
        variant.clearHullMods();
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id){
        if (ship.getOriginalOwner() >= 0) return;
        if (Global.getSector() == null || Global.getSector().getPlayerFleet() == null) return;

        //undo fix for weapons put in cargo
        CargoAPI cargo = Global.getSector().getPlayerFleet().getCargo();
        for (CargoStackAPI s : cargo.getStacksCopy()) {
            if (s.isWeaponStack() && s.getWeaponSpecIfWeapon().getWeaponId().startsWith("SKR_firecane")) {
                cargo.removeStack(s);
            }
        }
    }

    /** This doesn't work well when involving bonus xp, so don't use it for non-capital ships or built-in-s-mods! */
    private static void removeModRefundingStoryPoint(ShipVariantAPI variant, String modId) {
        boolean wasSMod = variant.getSMods().contains(modId);
        variant.removeMod(modId);
        variant.removePermaMod(modId);

        if (!wasSMod || refitTabFor(variant) == null) return;

        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.getPlayerStats().addStoryPoints(1);
        }
    }

    private static BoxedRefitTab refitTabFor(ShipVariantAPI variant) {
        BoxedRefitTab tab = BoxedRefitTab.get();
        return (tab != null && tab.getCurrentVariant() == variant) ? tab : null;
    }
}