package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
//import com.fs.starfarer.api.ui.Alignment;
//import com.fs.starfarer.api.ui.TooltipMakerAPI;
//import com.fs.starfarer.api.util.Misc;
//import static data.scripts.util.SKR_txt.txt;
//import java.awt.Color;

public class SKR_flavorHullmod_order2 extends BaseHullMod {
    
    @Override
    public int getDisplaySortOrder() {
        return 2001;
    }

    @Override
    public int getDisplayCategoryIndex() {
        return 3;
    }

}
