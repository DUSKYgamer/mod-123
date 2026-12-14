
package com.gammautility.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

/** Gamma Utility for Minecraft 1.21.11 / Fabric. */
public final class GammaUtilityClient implements ClientModInitializer {

    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(
                    Identifier.of("gammautility", "general")
            );

    private static KeyBinding gammaKey;
    private static boolean gammaEnabled;
    private static double previousGamma = 0.5D;
    private static boolean studioWasDown;

    private static final Path CONFIG =
            FabricLoader.getInstance().getConfigDir()
                    .resolve("gammautility.properties");

    private static final List<MacroProfile> MACROS = new ArrayList<>();

    private static MacroProfile runningMacro;
    private static int actionIndex;
    private static int waitTicks;
    private static boolean actionPressed;
    private static InputUtil.Key activeInput;
    private static boolean activeMouse;

    @Override
    public void onInitializeClient() {
        loadConfig();

        gammaKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding(
                        "key.gammautility.gamma",
                        InputUtil.Type.KEYSYM,
                        GLFW.GLFW_KEY_G,
                        CATEGORY
                )
        );

        ClientTickEvents.END_CLIENT_TICK.register(
                GammaUtilityClient::tick
        );
    }

    private static void tick(MinecraftClient client) {
        if (client.getWindow() == null) return;

        long window = client.getWindow().getHandle();

        // RIGHT ALT + G + R opens Macro Studio.
        boolean rightAlt =
                GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT)
                        == GLFW.GLFW_PRESS;

        boolean g =
                GLFW.glfwGetKey(window, GLFW.GLFW_KEY_G)
                        == GLFW.GLFW_PRESS;

        boolean r =
                GLFW.glfwGetKey(window, GLFW.GLFW_KEY_R)
                        == GLFW.GLFW_PRESS;

        boolean studioDown = rightAlt && g && r;

        boolean editorChordInProgress = rightAlt && g;

        if (!editorChordInProgress) {
            while (gammaKey.wasPressed()) {
                toggleGamma(client);
            }
        } else {
            while (gammaKey.wasPressed()) {
                // Consume G press used by editor shortcut.
            }
        }

        if (studioDown && !studioWasDown
                && client.currentScreen == null) {

            stopMacro();
            client.setScreen(new MacroStudioScreen());
        }

        studioWasDown = studioDown;

        if (client.currentScreen != null || client.player == null) {
            stopMacro();
            return;
        }

        for (MacroProfile macro : MACROS) {
            boolean down =
                    GLFW.glfwGetKey(window, macro.triggerKey)
                            == GLFW.GLFW_PRESS;

            if (down && !macro.triggerWasDown) {

                if (runningMacro == macro && macro.repeat) {
                    stopMacro();
                } else if (runningMacro == null) {
                    startMacro(macro);
                }
            }

            macro.triggerWasDown = down;
        }

        if (runningMacro != null) {
            advanceMacro();
        }
    }

    private static void toggleGamma(MinecraftClient client) {
        if (!gammaEnabled) {
            previousGamma = client.options.getGamma().getValue();
            client.options.getGamma().setValue(100.0D);
            gammaEnabled = true;
        } else {
            client.options.getGamma().setValue(previousGamma);
            gammaEnabled = false;
        }
    }

    private static void startMacro(MacroProfile macro) {
        if (macro.actions.isEmpty()) return;

        runningMacro = macro;
        actionIndex = 0;
        waitTicks = 0;
        actionPressed = false;
    }

    private static void advanceMacro() {
        if (runningMacro == null) return;

        if (waitTicks > 0) {
            waitTicks--;
            return;
        }

        if (actionPressed) {
            if (activeInput != null) {
                KeyBinding.setKeyPressed(activeInput, false);
            }

            activeInput = null;
            actionPressed = false;
            actionIndex++;

            if (actionIndex >= runningMacro.actions.size()) {
                if (runningMacro.repeat) {
                    actionIndex = 0;
                } else {
                    runningMacro = null;
                    return;
                }
            }

            waitTicks = delayTicks(runningMacro);
            return;
        }

        String action = runningMacro.actions.get(actionIndex);
        String[] p = action.split(":", 2);

        int code = Integer.parseInt(p[1]);

        activeMouse = p[0].equals("M");

        activeInput = (
                activeMouse
                        ? InputUtil.Type.MOUSE
                        : InputUtil.Type.KEYSYM
        ).createFromCode(code);

        KeyBinding.setKeyPressed(activeInput, true);
        actionPressed = true;
    }

    private static int delayTicks(MacroProfile macro) {
        // Minecraft client tick is normally about 50 ms.
        // Values below one tick cannot be guaranteed by tick-based playback.

        int min = Math.max(
                1,
                (int) Math.ceil(macro.minDelayMs / 50.0)
        );

        int max = Math.max(
                min,
                (int) Math.ceil(macro.maxDelayMs / 50.0)
        );

        return macro.randomDelay
                ? ThreadLocalRandom.current().nextInt(min, max + 1)
                : min;
    }

    private static void stopMacro() {
        if (activeInput != null) {
            KeyBinding.setKeyPressed(activeInput, false);
        }

        activeInput = null;
        activeMouse = false;
        actionPressed = false;
        runningMacro = null;
        actionIndex = 0;
        waitTicks = 0;
    }

    private static void saveConfig() {
        Properties p = new Properties();

        p.setProperty(
                "gammaEnabled",
                Boolean.toString(gammaEnabled)
        );

        p.setProperty(
                "macro.count",
                Integer.toString(MACROS.size())
        );

        for (int i = 0; i < MACROS.size(); i++) {
            MacroProfile m = MACROS.get(i);
            String k = "macro." + i + ".";

            p.setProperty(k + "name", m.name);
            p.setProperty(k + "trigger",
                    Integer.toString(m.triggerKey));
            p.setProperty(k + "random",
                    Boolean.toString(m.randomDelay));
            p.setProperty(k + "min",
                    Double.toString(m.minDelayMs));
            p.setProperty(k + "max",
                    Double.toString(m.maxDelayMs));
            p.setProperty(k + "repeat",
                    Boolean.toString(m.repeat));
            p.setProperty(k + "actions",
                    String.join(",", m.actions));
        }

        try {
            Files.createDirectories(CONFIG.getParent());

            try (OutputStream out = Files.newOutputStream(CONFIG)) {
                p.store(out, "Gamma Utility settings");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void loadConfig() {
        if (!Files.exists(CONFIG)) return;

        Properties p = new Properties();

        try (InputStream in = Files.newInputStream(CONFIG)) {
            p.load(in);

            int count = Math.max(
                    0,
                    Math.min(
                            100,
                            Integer.parseInt(
                                    p.getProperty("macro.count", "0")
                            )
                    )
            );

            for (int i = 0; i < count; i++) {
                String k = "macro." + i + ".";

                MacroProfile m = new MacroProfile(
                        p.getProperty(
                                k + "name",
                                "Macro " + (i + 1)
                        )
                );

                m.triggerKey = Integer.parseInt(
                        p.getProperty(k + "trigger", "82")
                );

                m.randomDelay = Boolean.parseBoolean(
                        p.getProperty(k + "random", "false")
                );

                m.minDelayMs = Math.max(
                        0.5,
                        Double.parseDouble(
                                p.getProperty(k + "min", "150")
                        )
                );

                m.maxDelayMs = Math.max(
                        m.minDelayMs,
                        Double.parseDouble(
                                p.getProperty(k + "max", "500")
                        )
                );

                m.repeat = Boolean.parseBoolean(
                        p.getProperty(k + "repeat", "false")
                );

                String actions = p.getProperty(k + "actions", "");

                if (!actions.isBlank()) {
                    for (String a : actions.split(",")) {
                        if (a.matches("[KM]:-?\\d+")) {
                            m.actions.add(a);
                        }
                    }
                }

                MACROS.add(m);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static String keyName(int code) {
        String name = GLFW.glfwGetKeyName(code, 0);

        if (name != null) {
            return name.toUpperCase();
        }

        return switch (code) {
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LEFT SHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RIGHT SHIFT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RIGHT ALT";
            case GLFW.GLFW_KEY_ENTER -> "ENTER";
            case GLFW.GLFW_KEY_ESCAPE -> "ESC";
            default -> "KEY " + code;
        };
    }

    private static final class MacroProfile {
        String name;
        int triggerKey = GLFW.GLFW_KEY_R;
        boolean randomDelay;
        double minDelayMs = 150.0;
        double maxDelayMs = 500.0;
        boolean repeat;
        boolean triggerWasDown;

        final List<String> actions = new ArrayList<>();

        MacroProfile(String name) {
            this.name = name;
        }
    }

    private static final class MacroStudioScreen extends Screen {

        private static final int PURPLE = 0xFF9B35FF;
        private static final int BRIGHT = 0xFFE9D7FF;
        private static final int PANEL = 0xF20B0817;

        private MacroProfile editing;
        private boolean waitingForAction;
        private boolean waitingForTrigger;

        private TextFieldWidget minField;
        private TextFieldWidget maxField;
        private TextFieldWidget nameField;

        private String status =
                "READY  //  CREATE YOUR FIRST MACRO";

        private int scroll;

        MacroStudioScreen() {
            super(Text.literal("Gamma Utility - Macro Studio"));
        }

        @Override
        protected void init() {
            clearChildren();

            int panelW = Math.min(760, width - 32);

            int panelH = editing == null
                    ? Math.min(height - 48, 430)
                    : 390;

            int left = (width - panelW) / 2;
            int top = (height - panelH) / 2;

            if (editing == null) {
                int y = top + 88;

                for (int i = 0; i < MACROS.size(); i++) {
                    final int index = i;
                    int cardY = y + i * 62;

                    addDrawableChild(
                            ButtonWidget.builder(
                                    Text.literal("EDIT"),
                                    b -> editMacro(MACROS.get(index))
                            ).dimensions(
                                    left + panelW - 164,
                                    cardY + 12,
                                    68,
                                    26
                            ).build()
                    );

                    addDrawableChild(
                            ButtonWidget.builder(
                                    Text.literal("DELETE"),
                                    b -> {
                                        MACROS.remove(index);
                                        saveConfig();
                                        init();
                                    }
                            ).dimensions(
                                    left + panelW - 88,
                                    cardY + 12,
                                    76,
                                    26
                            ).build()
                    );
                }

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("＋  CREATE MACRO"),
                                b -> {
                                    editing = new MacroProfile(
                                            "Macro " + (MACROS.size() + 1)
                                    );
                                    init();
                                }
                        ).dimensions(
                                left + 22,
                                top + panelH - 54,
                                panelW - 44,
                                36
                        ).build()
                );

            } else {
                int y = top + 78;

                nameField = new TextFieldWidget(
                        textRenderer,
                        left + 22,
                        y,
                        210,
                        22,
                        Text.literal("Macro name")
                );

                nameField.setMaxLength(32);
                nameField.setText(editing.name);
                addDrawableChild(nameField);

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("＋ ADD KEY"),
                                b -> {
                                    waitingForAction = true;
                                    waitingForTrigger = false;
                                    status = "PRESS A KEY TO ADD IT";
                                }
                        ).dimensions(
                                left + 22,
                                y + 42,
                                140,
                                28
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("LEFT CLICK"),
                                b -> {
                                    editing.actions.add(
                                            "M:" + GLFW.GLFW_MOUSE_BUTTON_LEFT
                                    );
                                    status = "LEFT CLICK ADDED";
                                }
                        ).dimensions(
                                left + 172,
                                y + 42,
                                126,
                                28
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("RIGHT CLICK"),
                                b -> {
                                    editing.actions.add(
                                            "M:" + GLFW.GLFW_MOUSE_BUTTON_RIGHT
                                    );
                                    status = "RIGHT CLICK ADDED";
                                }
                        ).dimensions(
                                left + 308,
                                y + 42,
                                132,
                                28
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("REMOVE LAST"),
                                b -> {
                                    if (!editing.actions.isEmpty()) {
                                        editing.actions.remove(
                                                editing.actions.size() - 1
                                        );
                                    }
                                }
                        ).dimensions(
                                left + 450,
                                y + 42,
                                126,
                                28
                        ).build()
                );

                minField = new TextFieldWidget(
                        textRenderer,
                        left + 22,
                        y + 122,
                        112,
                        22,
                        Text.literal("Min ms")
                );

                minField.setText(
                        Double.toString(editing.minDelayMs)
                );

                addDrawableChild(minField);

                maxField = new TextFieldWidget(
                        textRenderer,
                        left + 150,
                        y + 122,
                        112,
                        22,
                        Text.literal("Max ms")
                );

                maxField.setText(
                        Double.toString(editing.maxDelayMs)
                );

                addDrawableChild(maxField);

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal(
                                        "SPEED: " +
                                        (editing.randomDelay
                                                ? "RANDOM"
                                                : "SINGLE")
                                ),
                                b -> {
                                    editing.randomDelay =
                                            !editing.randomDelay;

                                    b.setMessage(
                                            Text.literal(
                                                    "SPEED: " +
                                                    (editing.randomDelay
                                                            ? "RANDOM"
                                                            : "SINGLE")
                                            )
                                    );
                                }
                        ).dimensions(
                                left + 286,
                                y + 119,
                                132,
                                28
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal(
                                        "REPEAT: " +
                                        (editing.repeat ? "ON" : "ONCE")
                                ),
                                b -> {
                                    editing.repeat = !editing.repeat;

                                    b.setMessage(
                                            Text.literal(
                                                    "REPEAT: " +
                                                    (editing.repeat
                                                            ? "ON"
                                                            : "ONCE")
                                            )
                                    );
                                }
                        ).dimensions(
                                left + 430,
                                y + 119,
                                132,
                                28
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("SET ACTIVATION KEY"),
                                b -> {
                                    waitingForTrigger = true;
                                    waitingForAction = false;
                                    status = "PRESS A KEY FOR ACTIVATION";
                                }
                        ).dimensions(
                                left + 22,
                                y + 164,
                                220,
                                28
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("DONE  ✓"),
                                b -> finishEdit()
                        ).dimensions(
                                left + panelW - 164,
                                y + 164,
                                142,
                                30
                        ).build()
                );

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("CANCEL"),
                                b -> {
                                    editing = null;
                                    init();
                                }
                        ).dimensions(
                                left + panelW - 310,
                                y + 164,
                                132,
                                30
                        ).build()
                );
            }
        }

        private void editMacro(MacroProfile macro) {
            editing = macro;
            init();
        }

        private void finishEdit() {
            try {
                editing.name = nameField.getText().isBlank()
                        ? "Macro " + (MACROS.size() + 1)
                        : nameField.getText().trim();

                editing.minDelayMs = Math.max(
                        0.5,
                        Double.parseDouble(minField.getText().trim())
                );

                editing.maxDelayMs = Math.max(
                        editing.minDelayMs,
                        Double.parseDouble(maxField.getText().trim())
                );

                if (!MACROS.contains(editing)) {
                    MACROS.add(editing);
                }

                saveConfig();
                editing = null;
                status = "MACRO SAVED";
                init();

            } catch (NumberFormatException e) {
                status = "INVALID DELAY  //  ENTER NUMBERS IN MS";
            }
        }

        @Override
        public boolean keyPressed(KeyInput input) {
            int key = input.key();

            if (waitingForAction) {
                if (key != GLFW.GLFW_KEY_ESCAPE) {
                    editing.actions.add("K:" + key);
                    status = "KEY ADDED  //  " + keyName(key);
                }

                waitingForAction = false;
                return true;
            }

            if (waitingForTrigger) {
                if (key != GLFW.GLFW_KEY_ESCAPE) {
                    editing.triggerKey = key;
                    status = "ACTIVATION KEY  //  " + keyName(key);
                }

                waitingForTrigger = false;
                return true;
            }

            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (editing != null) {
                    editing = null;
                    init();
                } else {
                    close();
                }

                return true;
            }

            return super.keyPressed(input);
        }

        @Override
        public void render(
                DrawContext c,
                int mouseX,
                int mouseY,
                float delta
        ) {
            c.fill(0, 0, width, height, 0x99030610);

            int w = Math.min(760, width - 32);

            int h = editing == null
                    ? Math.min(height - 48, 430)
                    : 390;

            int x = (width - w) / 2;
            int y = (height - h) / 2;

            c.fill(
                    x - 2,
                    y - 2,
                    x + w + 2,
                    y + h + 2,
                    0xFF6E20D8
            );

            c.fill(x, y, x + w, y + h, PANEL);

            c.fill(
                    x + 1,
                    y + 1,
                    x + w - 1,
                    y + 58,
                    0xFF17102A
            );

            c.fill(
                    x + 1,
                    y + 56,
                    x + w - 1,
                    y + 59,
                    PURPLE
            );

            c.fill(
                    x + 20,
                    y + 16,
                    x + 25,
                    y + 43,
                    PURPLE
            );

            c.drawTextWithShadow(
                    textRenderer,
                    Text.literal("GAMMA UTILITY"),
                    x + 38,
                    y + 13,
                    BRIGHT
            );

            c.drawTextWithShadow(
                    textRenderer,
                    Text.literal(
                            "MACRO STUDIO  //  CUSTOM INPUT SEQUENCES"
                    ),
                    x + 38,
                    y + 31,
                    0xFFB7A1D8
            );

            c.drawTextWithShadow(
                    textRenderer,
                    Text.literal("✦"),
                    x + w - 34,
                    y + 18,
                    PURPLE
            );

            if (editing == null) {
                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("YOUR MACROS"),
                        x + 22,
                        y + 70,
                        PURPLE
                );

                if (MACROS.isEmpty()) {
                    c.drawTextWithShadow(
                            textRenderer,
                            Text.literal(
                                    "No macros yet. Use the + button below to create your first macro."
                            ),
                            x + 22,
                            y + 103,
                            BRIGHT
                    );

                } else {
                    for (int i = 0; i < MACROS.size(); i++) {
                        MacroProfile m = MACROS.get(i);

                        int cy = y + 88 + i * 62 - scroll;

                        if (cy < y + 58 || cy > y + h - 50) {
                            continue;
                        }

                        c.fill(
                                x + 18,
                                cy,
                                x + w - 18,
                                cy + 50,
                                0xFF171329
                        );

                        c.fill(
                                x + 18,
                                cy,
                                x + 22,
                                cy + 50,
                                PURPLE
                        );

                        c.drawTextWithShadow(
                                textRenderer,
                                Text.literal(
                                        (i + 1) + "  //  " + m.name
                                ),
                                x + 34,
                                cy + 9,
                                BRIGHT
                        );

                        c.drawTextWithShadow(
                                textRenderer,
                                Text.literal(
                                        m.actions.size() +
                                        " actions  •  " +
                                        keyName(m.triggerKey) +
                                        "  •  " +
                                        (m.repeat ? "REPEAT" : "ONCE")
                                ),
                                x + 34,
                                cy + 27,
                                0xFFB7A1D8
                        );
                    }
                }

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("＋  ADD ANOTHER MACRO"),
                        x + 22,
                        y + h - 43,
                        PURPLE
                );

            } else {
                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                "MACRO EDITOR  //  " +
                                editing.actions.size() +
                                " ACTIONS"
                        ),
                        x + 22,
                        y + 70,
                        PURPLE
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("ACTION SEQUENCE"),
                        x + 22,
                        y + 111,
                        0xFFB7A1D8
                );

                // FIXED: formatAction belongs to MacroStudioScreen.
                String seq = editing.actions.isEmpty()
                        ? "EMPTY  //  ADD KEYBOARD OR MOUSE INPUTS"
                        : String.join(
                                "  +  ",
                                editing.actions.stream()
                                        .map(MacroStudioScreen::formatAction)
                                        .toList()
                        );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(seq),
                        x + 22,
                        y + 130,
                        BRIGHT
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("MIN DELAY (MS)"),
                        x + 22,
                        y + 188,
                        0xFFB7A1D8
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("MAX DELAY (MS)"),
                        x + 150,
                        y + 188,
                        0xFFB7A1D8
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                "MIN SETTING: 0.5 ms  •  TICK-BASED PLAYBACK: ABOUT 50 ms RESOLUTION"
                        ),
                        x + 22,
                        y + 265,
                        0xFFB7A1D8
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                "ACTIVATION: " + keyName(editing.triggerKey)
                        ),
                        x + 22,
                        y + 300,
                        BRIGHT
                );
            }

            c.drawTextWithShadow(
                    textRenderer,
                    Text.literal("STATUS  //  " + status),
                    x + 22,
                    y + h - 18,
                    0xFF62E6A8
            );

            super.render(c, mouseX, mouseY, delta);
        }

        private static String formatAction(String action) {
            String[] p = action.split(":", 2);
            int code = Integer.parseInt(p[1]);

            if (p[0].equals("M")) {
                return code == GLFW.GLFW_MOUSE_BUTTON_LEFT
                        ? "LEFT CLICK"
                        : "RIGHT CLICK";
            }

            return keyName(code);
        }

        @Override
        public boolean shouldPause() {
            return false;
        }
    }
}
