package cn.leader.ui.menu;

import cn.leader.util.IMinecraft;
import cn.leader.util.resource.LegacyPackConverter;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.util.Util;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class LegacyPackScreen extends Screen implements IMinecraft {
    private final Screen parent;
    private final List<Button> actions = new ArrayList<>();
    private Component status = Component.literal("拖入 ZIP 或文件夹，也可以选择文件导入");
    private boolean busy;
    private boolean failed;

    public LegacyPackScreen(Screen parent) {
        super(Component.literal("材质包"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        actions.clear();
        int y = buttonTop();
        addAction("导入并启用 1.8.9 材质包", y, this::chooseFile);
        addAction("管理材质包", y + 24, this::managePacks);
        addAction("打开材质包文件夹", y + 48, () -> Util.getPlatform().openPath(mc.getResourcePackDirectory()));
        addRenderableWidget(Button.builder(Component.literal("返回"), button -> onClose())
                .bounds((width - buttonWidth()) / 2, height - 28, buttonWidth(), 20).build());
    }

    private int buttonTop() {
        return Math.max(36, height / 2 - 56);
    }

    private int buttonWidth() {
        return Math.max(1, Math.min(250, width - 24));
    }

    private void addAction(String label, int y, Runnable action) {
        Button button = addRenderableWidget(Button.builder(Component.literal(label), ignored -> action.run())
                .bounds((width - buttonWidth()) / 2, y, buttonWidth(), 20).build());
        button.active = !busy;
        actions.add(button);
    }

    private void chooseFile() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(1);
            filters.put(stack.UTF8("*.zip")).flip();
            String selected = TinyFileDialogs.tinyfd_openFileDialog("Import 1.8.9 resource pack",
                    mc.getResourcePackDirectory().toString() + java.io.File.separator, filters, "ZIP resource pack", false);
            if (selected != null) importPacks(List.of(Path.of(selected)));
        } catch (RuntimeException | LinkageError exception) {
            failed = true;
            status = Component.literal("无法打开文件选择器，请将 ZIP 拖入此窗口");
        }
    }

    private void managePacks() {
        mc.setScreenAndShow(new PackSelectionScreen(mc.getResourcePackRepository(), repository -> {
            mc.options.updateResourcePacks(repository);
            mc.setScreenAndShow(this);
        }, mc.getResourcePackDirectory(), Component.literal("材质包")));
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        importPacks(List.copyOf(paths));
    }

    private void importPacks(List<Path> paths) {
        if (busy || paths.isEmpty()) return;
        if (paths.size() > 8) {
            failed = true;
            status = Component.literal("一次最多导入 8 个材质包");
            return;
        }
        busy = true;
        failed = false;
        status = Component.literal("正在转换…");
        actions.forEach(button -> button.active = false);
        var format = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES);
        Path directory = mc.getResourcePackDirectory();
        CompletableFuture.supplyAsync(() -> {
            List<LegacyPackConverter.Result> converted = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            for (Path path : paths) {
                try {
                    converted.add(LegacyPackConverter.convert(path, directory, format.major(), format.minor()));
                } catch (Exception exception) {
                    String reason = exception.getMessage();
                    errors.add(path.getFileName() + "：" + (reason == null ? "文件无法读取" : reason));
                }
            }
            return new ImportResult(converted, errors);
        }).whenComplete((result, error) -> mc.execute(() -> {
            busy = false;
            actions.forEach(button -> button.active = true);
            if (error == null) finishImport(result);
            else {
                failed = true;
                status = Component.literal("转换失败，请检查文件后重试");
            }
        }));
    }

    private void finishImport(ImportResult result) {
        var repository = mc.getResourcePackRepository();
        List<String> errors = new ArrayList<>(result.errors());
        int enabled = 0;
        int textures = 0;
        int skipped = 0;
        if (!result.converted().isEmpty()) {
            repository.reload();
            var selected = new LinkedHashSet<>(repository.getSelectedIds());
            for (var pack : result.converted()) {
                String id = "file/" + pack.output().getFileName();
                if (!repository.getAvailableIds().contains(id)) {
                    errors.add(pack.output().getFileName() + "：游戏未识别生成的材质包");
                    continue;
                }
                selected.add(id);
                enabled++;
                textures += pack.textures();
                skipped += pack.skipped();
            }
            if (enabled > 0) {
                repository.setSelected(selected);
                mc.options.updateResourcePacks(repository);
            }
        }
        failed = !errors.isEmpty();
        String message = enabled == 0 ? "导入失败：" + errors.getFirst()
                : "已启用 " + enabled + " 个包 · " + textures + " 张贴图";
        if (skipped > 0) message += " · 跳过 " + skipped + " 项";
        if (enabled > 0 && failed) message += "；" + errors.size() + " 个包失败：" + errors.getFirst();
        status = Component.literal(message);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.extractRenderState(context, mouseX, mouseY, delta);
        context.centeredText(font, title, width / 2, 18, 0xFFF2ECFA);
        int statusY = buttonTop() + 76;
        int textWidth = Math.max(1, Math.min(340, width - 24));
        var lines = font.split(status, textWidth);
        int maxLines = Math.max(0, (height - 30 - statusY) / font.lineHeight);
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
            context.text(font, lines.get(i), (width - textWidth) / 2, statusY + i * font.lineHeight,
                    failed ? 0xFFFF9C9C : 0xFFD4CEDF);
        }
    }

    @Override
    public void onClose() {
        if (!busy) mc.setScreenAndShow(parent);
    }

    private record ImportResult(List<LegacyPackConverter.Result> converted, List<String> errors) {
    }
}
