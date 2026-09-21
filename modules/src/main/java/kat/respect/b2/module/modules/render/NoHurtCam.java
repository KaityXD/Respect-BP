package kat.respect.b2.module.modules.render;

import kat.respect.b2.bridge.HurtCamBridge;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;

public class NoHurtCam extends Module {

    public NoHurtCam() {
        super("No Hurt Cam", "Removes camera shake and tilting when taking damage", Category.RENDER);
    }

    @Override
    protected void onEnable() {
        HurtCamBridge.setNoHurtCamEnabled(true);
    }

    @Override
    protected void onDisable() {
        HurtCamBridge.setNoHurtCamEnabled(false);
    }
}
