package org.admany.lc2h.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.config.ConfigManager;
import org.admany.lc2h.worldgen.lostcities.LostCityProfileOverrideManager;
import org.admany.lc2h.worldgen.lostcities.LostCitiesStreetModePolicy;
import mcjty.lostcities.setup.Config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class Lc2hConfigScreen extends Screen {
    private static final class UiTranslations {
        private static final String FALLBACK_LOCALE = "en_us";
        private static final Map<String, Map<String, String>> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

        private static Map<String, String> load(String locale) {
            String normalized = normalizeLocale(locale);
            return CACHE.computeIfAbsent(normalized, key -> {
                String resourcePath = "assets/" + LC2H.MODID + "/lang/" + key + ".json";
                try (var stream = Lc2hConfigScreen.class.getClassLoader().getResourceAsStream(resourcePath)) {
                    if (stream == null) {
                        return Map.of();
                    }
                    try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                        JsonElement el = JsonParser.parseReader(reader);
                        if (el == null || !el.isJsonObject()) {
                            return Map.of();
                        }
                        JsonObject obj = el.getAsJsonObject();
                        Map<String, String> map = new java.util.HashMap<>();
                        for (var entry : obj.entrySet()) {
                            if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                                map.put(entry.getKey(), entry.getValue().getAsString());
                            }
                        }
                        return map;
                    }
                } catch (Throwable ignored) {
                    return Map.of();
                }
            });
        }

        static String translate(String locale, String key) {
            if (key == null) {
                return "";
            }
            String normalized = normalizeLocale(locale);
            String value = load(normalized).get(key);
            if (value != null) {
                return value;
            }
            value = load(FALLBACK_LOCALE).get(key);
            return value != null ? value : key;
        }

        static String format(String locale, String key, Object... args) {
            String pattern = translate(locale, key);
            if (args == null || args.length == 0) {
                return pattern;
            }
            try {
                return String.format(Locale.ROOT, pattern, args);
            } catch (Throwable ignored) {
                return pattern;
            }
        }

        static Component component(String locale, String key, Object... args) {
            return Component.literal(format(locale, key, args));
        }
    }
    private static final int BG = 0x090909;
    private static final int FG = 0xEDEDED;
    private static final int MUTED = 0x7C7C7C;
    private static final int LINE = 0x2B2B2B;
    private static final int IDX_W = 22;

    private static final int KIND_HEADER = 0;
    private static final int KIND_TOGGLE = 1;
    private static final int KIND_CHOICE = 2;
    private static final int KIND_FIELD = 3;

    private static final class Row {
        int kind;
        int index;
        Component title = Component.empty();
        Component desc = Component.empty();
        List<FormattedCharSequence> descLines = List.of();
        boolean stacked;
        boolean enabled = true;
        Supplier<Boolean> toggleGet;
        Consumer<Boolean> toggleSet;
        String[] choices;
        Function<String, Component> choiceLabel;
        Supplier<String> choiceGet;
        Consumer<String> choiceSet;
        EditBox box;
        int y;
        int h;
        int cx;
        int cy;
        int cw;
        int ch;
        float hover;
        float on;
        float focus;
        float flash;
    }

    private final Screen parent;
    private final Lc2hConfigController controller;
    private final Lc2hConfigController.UiState uiState;
    private final String uiLocale;
    private final List<Row> rows = new ArrayList<>();

    private EditBox floatingVegetationBlocksBox;
    private EditBox cacheCapBox;
    private List<String> floatingVegetationInvalidTokens = List.of();

    private int contentLeft;
    private int contentWidth;
    private int headerBottom;
    private int footerTop;
    private int contentHeight;
    private int maxScroll;
    private float scroll;
    private float scrollTarget;

    private boolean pressing;
    private boolean dragging;
    private boolean barDragging;
    private double pressX;
    private double pressY;
    private float pressScroll;

    private boolean confirmVisible;
    private final int[][] cells = new int[3][4];
    private final float[] cellHover = new float[3];
    private final float[] cellFlash = new float[3];
    private final long openedAt = System.nanoTime();
    private long lastFrame = System.nanoTime();

    public Lc2hConfigScreen(Screen parent) {
        this(parent, new Lc2hConfigController(), preferredUiLocale());
    }

    private static String preferredUiLocale() {
        if (ConfigManager.CONFIG != null && ConfigManager.CONFIG.uiLocale != null && !ConfigManager.CONFIG.uiLocale.isBlank()) {
            return ConfigManager.CONFIG.uiLocale;
        }
        return ConfigManager.UI_LOCALE;
    }

    private Lc2hConfigScreen(Screen parent, Lc2hConfigController controller, String locale) {
        super(UiTranslations.component(locale, "lc2h.config.title"));
        this.parent = parent;
        this.controller = controller;
        this.uiState = controller.getUiState();
        this.uiLocale = normalizeLocale(locale);
    }

    private static String normalizeLocale(String locale) {
        if (locale == null || locale.isBlank()) {
            return "en_us";
        }
        return locale.toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private Component tr(String key, Object... args) {
        return UiTranslations.component(uiLocale, key, args);
    }

    private String trRaw(String key, Object... args) {
        return UiTranslations.format(uiLocale, key, args);
    }

    @Override
    protected void init() {
        super.init();
        this.rows.clear();
        this.confirmVisible = false;
        this.pressing = false;
        this.dragging = false;
        this.barDragging = false;
        this.floatingVegetationBlocksBox = null;
        this.cacheCapBox = null;

        final Lc2hConfigController.UiState working = this.uiState;

        header(tr("lc2h.config.section.generation"));
        toggle(tr("lc2h.config.option.city_blend_enabled.title"),
                tr("lc2h.config.option.city_blend_enabled.desc"),
                () -> working.cityBlendEnabled, v -> working.cityBlendEnabled = v);

        String profile = activeLostCitiesProfileName();
        boolean forcedLegacy = LostCitiesStreetModePolicy.requiresLegacyMode(profile);
        Component streetDesc = tr("lc2h.config.option.lostcities_street_mode.desc");
        if (forcedLegacy) {
            streetDesc = streetDesc.copy()
                    .append(" ")
                    .append(tr("lc2h.config.option.lostcities_street_mode.chaos_profile_note_prefix"))
                    .append(Component.literal("Legacy Mode"))
                    .append(tr("lc2h.config.option.lostcities_street_mode.chaos_profile_note_suffix"));
        }
        Row street = choice(tr("lc2h.config.option.lostcities_street_mode.title"), streetDesc,
                new String[]{"LEGACY", "HIERARCHICAL_GRID_V1"}, this::streetModeLabel,
                () -> forcedLegacy ? "LEGACY" : working.lostCitiesStreetGenerationMode,
                v -> working.lostCitiesStreetGenerationMode = v);
        street.enabled = !forcedLegacy;

        toggle(tr("lc2h.config.option.floating_vegetation_removal.title"),
                tr("lc2h.config.option.floating_vegetation_removal.desc"),
                () -> working.enableFloatingVegetationRemoval, v -> working.enableFloatingVegetationRemoval = v);
        Row veg = field(tr("lc2h.config.option.floating_vegetation_blocks.title"),
                tr("lc2h.config.option.floating_vegetation_blocks.desc"),
                working.floatingVegetationAdditionalBlocks, 4096, true);
        this.floatingVegetationBlocksBox = veg.box;
        veg.box.setResponder(value -> {
            working.floatingVegetationAdditionalBlocks = value;
            this.floatingVegetationInvalidTokens = ConfigManager.invalidFloatingVegetationTokens(value);
            layoutRows();
        });
        this.floatingVegetationInvalidTokens = ConfigManager.invalidFloatingVegetationTokens(working.floatingVegetationAdditionalBlocks);
        toggle(tr("lc2h.config.option.explosion_debris.title"),
                tr("lc2h.config.option.explosion_debris.desc"),
                () -> working.enableExplosionDebris, v -> working.enableExplosionDebris = v);

        header(tr("lc2h.config.section.memory"));
        Row cap = field(tr("lc2h.config.option.cache_combined_max_mb.title"),
                tr("lc2h.config.option.cache_combined_max_mb.desc"),
                String.valueOf(working.cacheCombinedMaxMB), 8, false);
        cap.box.setFilter(this::isNumericInput);
        this.cacheCapBox = cap.box;

        int n = 0;
        for (Row row : rows) {
            if (row.kind != KIND_HEADER) {
                row.index = ++n;
            }
            if (row.kind == KIND_TOGGLE) {
                row.on = Boolean.TRUE.equals(row.toggleGet.get()) ? 1f : 0f;
            }
        }
        layoutRows();
    }

    private Row header(Component title) {
        Row row = new Row();
        row.kind = KIND_HEADER;
        row.title = title;
        rows.add(row);
        return row;
    }

    private Row toggle(Component title, Component desc, Supplier<Boolean> get, Consumer<Boolean> set) {
        Row row = new Row();
        row.kind = KIND_TOGGLE;
        row.title = title;
        row.desc = desc;
        row.toggleGet = get;
        row.toggleSet = set;
        rows.add(row);
        return row;
    }

    private Row choice(Component title, Component desc, String[] values, Function<String, Component> label,
                       Supplier<String> get, Consumer<String> set) {
        Row row = new Row();
        row.kind = KIND_CHOICE;
        row.title = title;
        row.desc = desc;
        row.choices = values;
        row.choiceLabel = label;
        row.choiceGet = get;
        row.choiceSet = set;
        rows.add(row);
        return row;
    }

    private Row field(Component title, Component desc, String value, int maxLength, boolean stacked) {
        Row row = new Row();
        row.kind = KIND_FIELD;
        row.title = title;
        row.desc = desc;
        row.stacked = stacked;
        row.box = new EditBox(this.font, 0, -4000, 100, 18, title);
        row.box.setBordered(false);
        row.box.setMaxLength(maxLength);
        row.box.setValue(value == null ? "" : value);
        this.addWidget(row.box);
        rows.add(row);
        return row;
    }

    private void layoutRows() {
        int margin = Math.max(8, Math.min(28, this.width / 24));
        this.contentWidth = Math.max(200, Math.min(560, this.width - margin * 2));
        this.contentLeft = (this.width - this.contentWidth) / 2;
        int lh = this.font.lineHeight;
        this.headerBottom = lh * 2 + 16;
        this.footerTop = this.height - 26;

        boolean narrow = this.contentWidth < 360;
        int inner = this.contentWidth - IDX_W;
        int ctrlW = Math.max(76, Math.min(150, this.contentWidth * 30 / 100));
        int y = 4;
        for (Row row : rows) {
            row.y = y;
            if (row.kind == KIND_HEADER) {
                row.h = lh + 24;
                y += row.h;
                continue;
            }
            boolean stacked = narrow || row.stacked;
            int textW = stacked ? inner : Math.max(60, inner - ctrlW - 14);
            row.descLines = this.font.split(row.desc, textW);
            int textH = lh + 4 + row.descLines.size() * (lh + 1);
            int h;
            if (stacked) {
                h = 10 + textH + 8 + 16 + 10;
            } else {
                h = 10 + Math.max(textH, 16) + 10;
            }
            if (row.box != null && row.box == floatingVegetationBlocksBox && !floatingVegetationInvalidTokens.isEmpty()) {
                h += lh + 4;
            }
            row.h = h;
            row.stacked = stacked;
            row.cw = stacked ? inner : ctrlW;
            row.ch = 16;
            row.cx = this.contentLeft + IDX_W + (stacked ? 0 : inner - ctrlW);
            row.cy = stacked ? row.y + 10 + textH + 8 : row.y + (h - 16) / 2;
            y += h;
        }
        this.contentHeight = y + 8;
        int viewport = Math.max(0, this.footerTop - this.headerBottom);
        this.maxScroll = Math.max(0, this.contentHeight - viewport);
        this.scrollTarget = Math.max(0, Math.min(this.maxScroll, this.scrollTarget));
        this.scroll = Math.max(0, Math.min(this.maxScroll, this.scroll));
    }

    private int bodyTop() {
        return this.headerBottom;
    }

    private int bodyBottom() {
        return this.footerTop;
    }

    private String activeLostCitiesProfileName() {
        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (minecraft.level != null) {
                String overrideName = LostCityProfileOverrideManager
                        .overrideName(minecraft.level.dimension()).orElse(null);
                if (overrideName != null && !overrideName.isBlank()) {
                    return overrideName.trim();
                }
                String profileName = Config.getProfileForDimension(minecraft.level.dimension());
                if (profileName != null && !profileName.isBlank()) {
                    return profileName.trim();
                }
            }
            if (Config.profileFromClient != null && !Config.profileFromClient.isBlank()) {
                return Config.profileFromClient.trim();
            }
            String selectedProfile = Config.SELECTED_PROFILE.get();
            return selectedProfile == null ? null : selectedProfile.trim();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Component streetModeLabel(String mode) {
        if ("HIERARCHICAL_GRID_V1".equalsIgnoreCase(mode)) {
            return tr("lc2h.config.option.lostcities_street_mode.value.hierarchical");
        }
        return tr("lc2h.config.option.lostcities_street_mode.value.legacy");
    }

    private boolean isNumericInput(String value) {
        if (value == null || value.isEmpty()) {
            return true;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private Lc2hConfigController.FormValues buildFormValues() {
        return new Lc2hConfigController.FormValues(
                null, null, null, null, null, null, null, null,
                floatingVegetationBlocksBox == null ? null : floatingVegetationBlocksBox.getValue(),
                null, null,
                cacheCapBox == null ? null : cacheCapBox.getValue(),
                null, null);
    }

    private static int col(int rgb, float alpha) {
        int a = Math.max(4, Math.min(255, Math.round(alpha * 255f)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static float ease(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        float inv = 1f - c;
        return 1f - inv * inv * inv * inv;
    }

    private static float approach(float current, float target, float rate, float dt) {
        float next = current + (target - current) * (1f - (float) Math.exp(-rate * dt));
        return Math.abs(next - target) < 0.004f ? target : next;
    }

    private static boolean inside(int[] rect, double x, double y) {
        return x >= rect[0] && x < rect[0] + rect[2] && y >= rect[1] && y < rect[1] + rect[3];
    }

    private static void setRect(int[] rect, int x, int y, int w, int h) {
        rect[0] = x;
        rect[1] = y;
        rect[2] = w;
        rect[3] = h;
    }

    private String fit(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int limit = Math.max(0, maxWidth - this.font.width(ellipsis));
        int end = text.length();
        while (end > 0 && this.font.width(text.substring(0, end)) > limit) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    private int spaced(GuiGraphics graphics, String text, int x, int y, int color, int gap) {
        int cx = x;
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            drawPlain(graphics, ch, cx, y, color);
            cx += this.font.width(ch) + gap;
        }
        return cx - x;
    }

    private int spacedWidth(String text, int gap) {
        int w = 0;
        for (int i = 0; i < text.length(); i++) {
            w += this.font.width(String.valueOf(text.charAt(i))) + gap;
        }
        return w;
    }

    private void drawPlain(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(this.font, text, x, y, color, false);
    }

    private void drawPlain(GuiGraphics graphics, FormattedCharSequence text, int x, int y, int color) {
        graphics.drawString(this.font, text, x, y, color, false);
    }

    private void outline(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - lastFrame) / 1.0e9f);
        lastFrame = now;
        float elapsed = (now - openedAt) / 1.0e6f;

        scroll = approach(scroll, scrollTarget, 14f, dt);
        int lh = this.font.lineHeight;
        graphics.fill(0, 0, this.width, this.height, col(BG, 1f));

        int bodyTop = bodyTop();
        int bodyBottom = bodyBottom();
        int mx = confirmVisible ? -1 : mouseX;
        int my = confirmVisible ? -1 : mouseY;

        graphics.enableScissor(0, bodyTop, this.width, bodyBottom);
        int baseY = bodyTop - Math.round(scroll);
        int seq = 0;
        for (Row row : rows) {
            int top = baseY + row.y;
            float enter = ease((elapsed - 160f - seq * 70f) / 420f);
            seq++;
            if (top + row.h < bodyTop - 2 || top > bodyBottom + 2) {
                if (row.box != null) {
                    row.box.setY(-4000);
                }
                continue;
            }
            int slide = Math.round((1f - enter) * 16f);
            int left = this.contentLeft;
            if (row.kind == KIND_HEADER) {
                String label = row.title.getString().toUpperCase(Locale.ROOT);
                spaced(graphics, label, left + slide, top + 12, col(MUTED, enter), 2);
                continue;
            }
            boolean hover = mx >= left && mx < left + this.contentWidth && my >= Math.max(top, bodyTop)
                    && my < Math.min(top + row.h, bodyBottom);
            row.hover = approach(row.hover, hover && row.enabled ? 1f : 0f, 16f, dt);
            row.flash = approach(row.flash, 0f, 7f, dt);
            if (row.kind == KIND_TOGGLE) {
                row.on = approach(row.on, Boolean.TRUE.equals(row.toggleGet.get()) ? 1f : 0f, 18f, dt);
            }

            graphics.fill(left, top, left + this.contentWidth, top + 1, col(LINE, enter));
            graphics.fill(left, top, left + Math.round(this.contentWidth * row.hover), top + 1, col(FG, enter));

            int tx = left + IDX_W + slide;
            String idx = String.format(Locale.ROOT, "%02d", row.index);
            drawPlain(graphics, idx, left + slide, top + 11, col(row.hover > 0.5f ? FG : MUTED, enter));
            int titleW = row.stacked ? row.cw : this.contentWidth - IDX_W - row.cw - 14;
            drawPlain(graphics, fit(row.title.getString(), titleW), tx, top + 10,
                    col(row.enabled ? FG : MUTED, enter));
            int ly = top + 10 + lh + 4;
            for (FormattedCharSequence line : row.descLines) {
                drawPlain(graphics, line, tx, ly, col(MUTED, enter));
                ly += lh + 1;
            }

            int cy = baseY + row.cy;
            int cx = row.cx + slide;
            float flash = row.flash;
            if (row.kind == KIND_TOGGLE) {
                int w = 58;
                int x0 = row.stacked ? cx : cx + row.cw - w;
                int half = w / 2;
                outline(graphics, x0, cy, w, row.ch, col(FG, enter * (0.35f + 0.65f * row.on)));
                int fillX = x0 + Math.round(row.on * half);
                graphics.fill(fillX, cy, fillX + half, cy + row.ch, col(FG, enter));
                boolean onCovered = row.on > 0.5f;
                drawPlain(graphics, "OFF", x0 + (half - this.font.width("OFF")) / 2, cy + 4,
                        col(onCovered ? FG : BG, enter));
                drawPlain(graphics, "ON", x0 + half + (half - this.font.width("ON")) / 2, cy + 4,
                        col(onCovered ? BG : FG, enter));
            } else if (row.kind == KIND_CHOICE) {
                outline(graphics, cx, cy, row.cw, row.ch, col(row.enabled ? FG : LINE, enter * (0.35f + 0.65f * row.hover)));
                int wipe = Math.round(row.cw * Math.max(row.hover, flash));
                graphics.fill(cx, cy, cx + wipe, cy + row.ch, col(FG, enter));
                String label = fit(row.choiceLabel.apply(row.choiceGet.get()).getString().toUpperCase(Locale.ROOT), row.cw - 10);
                int lx = cx + (row.cw - this.font.width(label)) / 2;
                boolean covered = wipe > row.cw / 2;
                drawPlain(graphics, label, lx, cy + 4, col(row.enabled ? (covered ? BG : FG) : MUTED, enter));
            } else if (row.kind == KIND_FIELD) {
                row.focus = approach(row.focus, row.box.isFocused() ? 1f : 0f, 16f, dt);
                row.box.setX(cx + 3);
                row.box.setY(cy + 4);
                row.box.setWidth(row.cw - 6);
                row.box.setAlpha(enter);
                row.box.setTextColor(col(FG, 1f));
                row.box.render(graphics, mouseX, mouseY, partialTick);
                graphics.fill(cx, cy + row.ch, cx + row.cw, cy + row.ch + 1, col(LINE, enter));
                graphics.fill(cx, cy + row.ch, cx + Math.round(row.cw * Math.max(row.focus, row.hover * 0.4f)),
                        cy + row.ch + 1, col(FG, enter));
                if (row.box == floatingVegetationBlocksBox && !floatingVegetationInvalidTokens.isEmpty()) {
                    String msg = "! " + trRaw("lc2h.config.option.floating_vegetation_blocks.invalid",
                            String.join(", ", floatingVegetationInvalidTokens));
                    drawPlain(graphics, fit(msg, row.cw), cx, cy + row.ch + 6, col(FG, enter));
                }
            }
        }
        int endY = baseY + contentHeight - 8;
        graphics.fill(this.contentLeft, endY, this.contentLeft + this.contentWidth, endY + 1, col(LINE, 1f));
        graphics.disableScissor();

        if (maxScroll > 0) {
            int trackH = bodyBottom - bodyTop;
            int thumbH = Math.max(14, trackH * trackH / Math.max(trackH, contentHeight));
            int thumbY = bodyTop + Math.round((trackH - thumbH) * (scroll / maxScroll));
            int sx = this.width - 3;
            graphics.fill(sx, bodyTop, sx + 1, bodyBottom, col(LINE, 1f));
            graphics.fill(sx - 1, thumbY, sx + 2, thumbY + thumbH, col(FG, 1f));
        }

        float headIn = ease(elapsed / 520f);
        graphics.fill(0, 0, this.width, this.headerBottom, col(BG, 1f));
        int hx = this.contentLeft;
        int logoW = spaced(graphics, "LC\u00B2H", hx, 8, col(FG, headIn), 1);
        spaced(graphics, "CONFIG", hx + logoW + 8, 8, col(MUTED, headIn), 1);
        Component status = controller.getStatusMessage();
        String sub;
        int subColor;
        if (confirmVisible) {
            sub = "! " + tr("lc2h.config.modal.unsaved.title").getString() + " " + tr("lc2h.config.modal.unsaved.summary").getString();
            subColor = FG;
        } else if (status == null || status.getString().isEmpty()) {
            sub = "";
            subColor = MUTED;
        } else {
            sub = (controller.getStatusColor() == 0xFF5555 ? "ERR  " : "OK  ") + status.getString();
            subColor = FG;
        }
        drawPlain(graphics, fit(sub, this.contentWidth), hx, 10 + lh, col(subColor, headIn));
        int ruleW = Math.round(this.width * ease((elapsed - 120f) / 700f));
        graphics.fill(0, this.headerBottom - 1, this.width, this.headerBottom, col(LINE, 1f));
        graphics.fill(0, this.headerBottom - 1, ruleW, this.headerBottom, col(FG, 1f));

        graphics.fill(0, this.footerTop, this.width, this.height, col(BG, 1f));
        graphics.fill(0, this.footerTop, this.width, this.footerTop + 1, col(LINE, 1f));
        String[] labels = confirmVisible
                ? new String[]{tr("lc2h.config.modal.unsaved.save").getString(), tr("lc2h.config.modal.unsaved.discard").getString(), tr("lc2h.config.modal.unsaved.cancel").getString()}
                : new String[]{tr("lc2h.config.button.apply_save").getString(), tr("lc2h.config.button.open_config_file").getString(), tr("lc2h.config.button.done").getString()};
        int cellW = this.contentWidth / 3;
        int cellH = this.height - this.footerTop - 1;
        for (int i = 0; i < 3; i++) {
            setRect(cells[i], this.contentLeft + cellW * i, this.footerTop + 1, cellW, cellH);
            boolean h = inside(cells[i], mouseX, mouseY);
            cellHover[i] = approach(cellHover[i], h ? 1f : 0f, 18f, dt);
            cellFlash[i] = approach(cellFlash[i], 0f, 6f, dt);
            boolean primary = i == 0;
            float fillAmt = Math.max(primary ? 1f : cellHover[i], cellFlash[i]);
            int fh = Math.round(cellH * fillAmt);
            if (primary && !h) {
                fh = cellH;
            }
            if (primary && h) {
                fh = cellH;
            }
            graphics.fill(cells[i][0], cells[i][1] + cellH - fh, cells[i][0] + cellW, cells[i][1] + cellH,
                    col(FG, primary ? (0.88f + 0.12f * cellHover[i]) : 1f));
            if (i > 0) {
                graphics.fill(cells[i][0], cells[i][1] + 4, cells[i][0] + 1, cells[i][1] + cellH - 4, col(LINE, 1f));
            }
            String text = fit(labels[i].toUpperCase(Locale.ROOT), cellW - 8);
            int tw = spacedWidth(text, 1);
            boolean covered = fh > cellH / 2;
            spaced(graphics, text, cells[i][0] + (cellW - tw) / 2, cells[i][1] + (cellH - lh) / 2 + 1,
                    col(covered ? BG : FG, 1f), 1);
        }
    }

    private boolean inBody(double mouseX, double mouseY) {
        return mouseY >= bodyTop() && mouseY < bodyBottom();
    }

    private Row editBoxAt(double mouseX, double mouseY) {
        int baseY = bodyTop() - Math.round(scroll);
        for (Row row : rows) {
            if (row.box != null) {
                int cy = baseY + row.cy;
                if (mouseX >= row.cx && mouseX < row.cx + row.cw && mouseY >= cy && mouseY < cy + row.ch + 2) {
                    return row;
                }
            }
        }
        return null;
    }

    private void activate(double mouseX, double mouseY) {
        int baseY = bodyTop() - Math.round(scroll);
        for (Row row : rows) {
            int top = baseY + row.y;
            if (row.kind == KIND_HEADER || mouseY < top || mouseY >= top + row.h
                    || mouseX < this.contentLeft || mouseX >= this.contentLeft + this.contentWidth) {
                continue;
            }
            if (row.kind == KIND_TOGGLE) {
                row.toggleSet.accept(!Boolean.TRUE.equals(row.toggleGet.get()));
                row.flash = 1f;
                controller.playClickSound();
            } else if (row.kind == KIND_CHOICE && row.enabled) {
                String current = row.choiceGet.get();
                int idx = 0;
                for (int i = 0; i < row.choices.length; i++) {
                    if (row.choices[i].equalsIgnoreCase(current)) {
                        idx = i;
                    }
                }
                row.choiceSet.accept(row.choices[(idx + 1) % row.choices.length]);
                row.flash = 1f;
                controller.playClickSound();
            }
            return;
        }
    }

    private void cellAction(int i) {
        cellFlash[i] = 1f;
        controller.playClickSound();
        if (confirmVisible) {
            if (i == 0) {
                applyChanges(true);
            } else if (i == 1) {
                Minecraft.getInstance().setScreen(parent);
            } else {
                confirmVisible = false;
            }
            return;
        }
        if (i == 0) {
            applyChanges(false);
        } else if (i == 1) {
            controller.openConfigFile();
        } else {
            onClose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        for (int i = 0; i < 3; i++) {
            if (inside(cells[i], mouseX, mouseY)) {
                cellAction(i);
                return true;
            }
        }
        if (confirmVisible) {
            return true;
        }
        if (maxScroll > 0 && mouseX >= this.width - 10 && inBody(mouseX, mouseY)) {
            barDragging = true;
            scrollToBar(mouseY);
            return true;
        }
        if (inBody(mouseX, mouseY)) {
            if (editBoxAt(mouseX, mouseY) != null) {
                return super.mouseClicked(mouseX, mouseY, button);
            }
            this.setFocused(null);
            pressing = true;
            dragging = false;
            pressX = mouseX;
            pressY = mouseY;
            pressScroll = scroll;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void scrollToBar(double mouseY) {
        int bodyTop = bodyTop();
        int trackH = Math.max(1, bodyBottom() - bodyTop);
        float t = (float) ((mouseY - bodyTop) / trackH);
        scrollTarget = Math.max(0, Math.min(maxScroll, t * maxScroll));
        scroll = scrollTarget;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (barDragging) {
            scrollToBar(mouseY);
            return true;
        }
        if (pressing) {
            if (!dragging && Math.abs(mouseY - pressY) > 4) {
                dragging = true;
            }
            if (dragging) {
                float next = pressScroll - (float) (mouseY - pressY);
                scrollTarget = Math.max(0, Math.min(maxScroll, next));
                scroll = scrollTarget;
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean handled = pressing || barDragging;
        if (pressing && !dragging) {
            activate(pressX, pressY);
        }
        pressing = false;
        dragging = false;
        barDragging = false;
        if (handled) {
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!confirmVisible && maxScroll > 0) {
            scrollTarget = Math.max(0, Math.min(maxScroll, scrollTarget - (float) delta * 30f));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private void applyChanges(boolean closeAfter) {
        controller.applyChanges(buildFormValues(), Minecraft.getInstance());
        if (closeAfter) {
            Minecraft.getInstance().setScreen(parent);
        }
    }

    @Override
    public void onClose() {
        if (confirmVisible) {
            confirmVisible = false;
            return;
        }
        if (controller.hasUnsavedChanges(buildFormValues())) {
            confirmVisible = true;
            return;
        }
        Minecraft.getInstance().setScreen(parent);
    }
}