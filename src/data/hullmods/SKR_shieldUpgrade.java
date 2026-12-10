package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import static data.scripts.util.SKR_txt.txt;
import java.awt.Color;

public class SKR_shieldUpgrade extends BaseHullMod {
    
    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        
        ShieldAPI shield = ship.getShield();
        if (shield == null) {
                ship.setShield(ShieldAPI.ShieldType.OMNI, 0.4f, 1f, 90);
        }
    }
    
    @Override
    public int getDisplaySortOrder() {
        return 2000;
    }

    @Override
    public int getDisplayCategoryIndex() {
        return 3;
    }
}
