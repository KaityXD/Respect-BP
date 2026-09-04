package kat.respect.b2.gui.entity;

import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Factory that converts Module settings into modular UIEntity components.
 */
public final class UISettingFactory {

    private UISettingFactory() {}

    public static List<UIEntity> createEntitiesForModule(Module module) {
        List<UIEntity> list = new ArrayList<>();
        if (module == null) return list;

        // Keybind setting at the top of settings
        UIKeybind keybind = new UIKeybind("Keybind", module.getKey());
        keybind.onBind(module::setKey);
        keybind.fillWidth(true);
        keybind.margin(3f);
        list.add(keybind);

        for (Setting<?> setting : module.getSettings()) {
            UIEntity entity = createForSetting(setting);
            if (entity != null) {
                entity.fillWidth(true);
                entity.margin(3f);
                list.add(entity);
            }
        }
        return list;
    }

    public static UIEntity createForSetting(Setting<?> setting) {
        if (setting == null) return null;

        if (setting instanceof BooleanSetting bs) {
            UIContainer row = UIContainer.row(6f);
            row.fillWidth(true);
            row.size(0, 20f);

            UIText label = new UIText(bs.getName()).size(9.5f).color(0xFFF1F5F9);
            label.fillWidth(true);
            label.fillHeight(true);
            label.centerY();

            UISwitch sw = new UISwitch(bs.getValue());
            sw.onToggle(val -> bs.setValue(val));

            row.add(label);
            row.add(sw);
            return row;
        } else if (setting instanceof NumberSetting ns) {
            UISlider slider = new UISlider(ns.getName(), ns.getMin(), ns.getMax(), ns.getValue(), ns.getIncrement());
            slider.onChange(ns::setValue);
            slider.fillWidth(true);
            return slider;
        } else if (setting instanceof ModeSetting ms) {
            UIDropdown dd = new UIDropdown(ms.getName(), ms.getModes(), ms.getValue());
            dd.onSelect(ms::setValue);
            dd.fillWidth(true);
            return dd;
        } else if (setting instanceof EnumSetting<?> es) {
            List<String> modes = new ArrayList<>();
            for (Enum<?> e : es.getValue().getDeclaringClass().getEnumConstants()) {
                modes.add(e.name());
            }
            UIDropdown dd = new UIDropdown(es.getName(), modes, es.getValue().name());
            dd.onSelect(name -> {
                for (Enum<?> e : es.getValue().getDeclaringClass().getEnumConstants()) {
                    if (e.name().equalsIgnoreCase(name)) {
                        setEnumHelper(es, e);
                        break;
                    }
                }
            });
            dd.fillWidth(true);
            return dd;
        } else if (setting instanceof ColorSetting cs) {
            UIColorPicker cp = new UIColorPicker(cs);
            cp.fillWidth(true);
            return cp;
        } else if (setting instanceof KeySetting ks) {
            UIKeybind kb = new UIKeybind(ks.getName(), ks.getValue());
            kb.onBind(ks::setValue);
            kb.fillWidth(true);
            return kb;
        } else if (setting instanceof StringSetting ss) {
            UIContainer row = UIContainer.column(4f);
            row.fillWidth(true);
            row.size(0, 48f);

            UIText label = new UIText(ss.getName()).size(9.5f).color(0xFFF1F5F9);
            UITextInput input = new UITextInput("Enter text...").text(ss.getValue());
            input.onChange(ss::setValue);
            input.fillWidth(true);

            row.add(label);
            row.add(input);
            return row;
        } else if (setting instanceof RangeSetting rs) {
            UIContainer col = UIContainer.column(4f);
            col.fillWidth(true);
            col.size(0, 52f);

            UISlider minSlider = new UISlider(rs.getName() + " Min", rs.getMin(), rs.getMax(), rs.getMinValue(), rs.getIncrement());
            UISlider maxSlider = new UISlider(rs.getName() + " Max", rs.getMin(), rs.getMax(), rs.getMaxValue(), rs.getIncrement());

            minSlider.onChange(rs::setMinValue);
            maxSlider.onChange(rs::setMaxValue);

            minSlider.fillWidth(true);
            maxSlider.fillWidth(true);

            col.add(minSlider);
            col.add(maxSlider);
            return col;
        }

        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Enum<T>> void setEnumHelper(EnumSetting<?> es, Enum<?> e) {
        ((EnumSetting<T>) es).setValue((T) e);
    }
}
