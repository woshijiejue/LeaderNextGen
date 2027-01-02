package cn.leader.module;

import cn.leader.Client;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.KeyEvent;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.module.impl.client.NetEaseMusic;
import cn.leader.module.impl.combat.AutoProjectiles;
import cn.leader.module.impl.combat.AutoWeapon;
import cn.leader.module.impl.combat.Backtrack;
import cn.leader.module.impl.combat.KillAura;
import cn.leader.module.impl.combat.Velocity;
import cn.leader.module.impl.misc.BlockDebug;
import cn.leader.module.impl.misc.Disabler;
import cn.leader.module.impl.misc.GuiMove;
import cn.leader.module.impl.misc.Timer;
import cn.leader.module.impl.movement.AntiVoid;
import cn.leader.module.impl.movement.FastWeb;
import cn.leader.module.impl.movement.Flight;
import cn.leader.module.impl.movement.Speed;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.impl.movement.Sprint;
import cn.leader.module.impl.movement.Strafe;
import cn.leader.module.impl.player.AntiAFK;
import cn.leader.module.impl.player.AntiBot;
import cn.leader.module.impl.player.AutoRespawn;
import cn.leader.module.impl.player.AutoTool;
import cn.leader.module.impl.player.BedBreaker;
import cn.leader.module.impl.player.Blink;
import cn.leader.module.impl.player.ChestAura;
import cn.leader.module.impl.player.ChestStealer;
import cn.leader.module.impl.player.InvManager;
import cn.leader.module.impl.player.FastPlace;
import cn.leader.module.impl.player.NoJumpDelay;
import cn.leader.module.impl.visual.*;
import cn.leader.module.value.Value;
import cn.leader.util.IMinecraft;

import java.lang.reflect.Field;
import java.util.*;

public class ModuleManager implements IMinecraft {
    private final Map<String, Module> moduleMap = new LinkedHashMap<>();

    public ModuleManager() {
        instance.getEventManager().register(this);

        addModules(
                 new Sprint(),
                 new Timer(),
                 new Disabler(),
                 new GuiMove(),
                 new BlockDebug(),
                 new NoJumpDelay(),
                 new Velocity(),
                 new Backtrack(),
                  new ClickGUI(),
                  new HUD(),
                  new CustomFont(),
                  new PostProcessing(),
                  new NoHurtCam(),
                 new NoFov(),
                 new NoFog(),
                 new Brightness(),
                 new ModuleList(),
                 new MaterialBar(),
                 new WaterMark(),
                 new Strafe(),
                 new Speed(),
                 new Flight(),
                 new WorldTweaks(),
                 new RainEffects(),
                 new MusicOverlay(),
                 new Notifications(),
                 new ColdMistWorld(),
                 new SkyEffects(),
                 new ChestESP(),
                 new TargetESP(),
                 new WaterFilm(),
                 new KillAura(),
                 new AutoWeapon(),
                 new AutoProjectiles(),
                 new NoSlow(),
                 new Animation(),
                 new ClientSetting(),
                 new NetEaseMusic(),
                 new ESP(),
                 new AntiVoid(),
                 new FastWeb(),
                 new Scaffold(),
                 new TargetHUD(),
                 new InfoHUD(),
                 new PotionHUD(),
                 new AutoTool(),
                 new BedBreaker(),
                 new FastPlace(),
                 new AutoRespawn(),
                 new AntiAFK(),
                 new AntiBot(),
                 new Blink(),
                 new ChestAura(),
                 new ChestStealer(),
                 new InvManager()
        );

        sortModules();
    }

    public void addModules(Module... modulesArray) {
        for (Module module : modulesArray) {
            reflectModuleValues(module);
            moduleMap.put(module.getClass().getSimpleName(), module);
        }
    }

    private void reflectModuleValues(Module module) {
        try {
            Class<?> clazz = module.getClass();
            while (clazz != null && clazz != Object.class) {
                for (Field field : clazz.getDeclaredFields()) {
                    if (Value.class.isAssignableFrom(field.getType())) {
                        field.setAccessible(true);
                        Object valueObject = field.get(module);
                        if (valueObject != null) module.getValues().add((Value) valueObject);
                    }
                }
                clazz = clazz.getSuperclass();
            }
        } catch (Exception e) {
            Client.logger.debug(e.getMessage());
        }
    }

    private void sortModules() {
        List<Module> moduleList = new ArrayList<>(moduleMap.values());
        moduleList.sort(Comparator.comparing(Module::getName));
        moduleMap.clear();
        for (Module module : moduleList) moduleMap.put(module.getClass().getSimpleName(), module);
    }

    public <T extends Module> T getModule(Class<T> clazz) {
        return clazz.cast(moduleMap.get(clazz.getSimpleName()));
    }

    @EventTarget
    private void onKey(KeyEvent event) {
        if (event.getKey() <= 0 || mc.gui.screen() != null) return;

        for (Module module : moduleMap.values()) {
            if (module.getKey() == event.getKey()) {
                module.toggle();
            }
        }
    }

    public Map<String, Module> getModuleMap() {
        return this.moduleMap;
    }
}
