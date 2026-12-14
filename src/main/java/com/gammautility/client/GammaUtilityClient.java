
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

public final class GammaUtilityClient implements ClientModInitializer {

    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(
                    Identifier.of("gammautility", "general")
            );

    private static KeyBinding gammaKey;

    private static boolean gammaEnabled = false;
    private static double previousGamma = 0.5D;

    private static boolean rightAltWasDown = false;

    private static final Path CONFIG =
            FabricLoader.getInstance()
                    .getConfigDir()
                    .resolve("gammautility.properties");

    private static final List<MacroProfile> MACROS = new ArrayList<>();

    private static MacroProfile runningMacro;

    private static int actionIndex = 0;
    private static int waitTicks = 0;

    private static boolean actionPressed = false;

    private static InputUtil.Key activeInput;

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

    // --------------------------------------------------
    // MAIN TICK
    // --------------------------------------------------

    private static void tick(MinecraftClient client) {

        if (client.getWindow() == null) {
            return;
        }

        long window = client.getWindow().getHandle();

        boolean rightAlt =
                GLFW.glfwGetKey(
                        window,
                        GLFW.GLFW_KEY_RIGHT_ALT
                ) == GLFW.GLFW_PRESS;

        // RIGHT ALT ALONE OPENS MACRO STUDIO
        if (rightAlt && !rightAltWasDown
                && client.currentScreen == null) {

            stopMacro();

            client.setScreen(new MacroStudioScreen());
        }

        rightAltWasDown = rightAlt;

        // GAMMA TOGGLE
        while (gammaKey.wasPressed()) {

            toggleGamma(client);
        }

        // Stop macro when screen is open or player is unavailable
        if (client.currentScreen != null || client.player == null) {

            stopMacro();
            return;
        }

        // MACRO ACTIVATION
        for (MacroProfile macro : MACROS) {

            boolean down =
                    GLFW.glfwGetKey(
                            window,
                            macro.triggerKey
                    ) == GLFW.GLFW_PRESS;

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

    // --------------------------------------------------
    // GAMMA
    // --------------------------------------------------

    private static void toggleGamma(MinecraftClient client) {

        if (!gammaEnabled) {

            previousGamma =
                    client.options.getGamma().getValue();

            client.options.getGamma().setValue(100.0D);

            gammaEnabled = true;

        } else {

            client.options.getGamma().setValue(previousGamma);

            gammaEnabled = false;
        }
    }

    // --------------------------------------------------
    // MACRO PLAYBACK
    // --------------------------------------------------

    private static void startMacro(MacroProfile macro) {

        if (macro.actions.isEmpty()) {
            return;
        }

        runningMacro = macro;

        actionIndex = 0;
        waitTicks = 0;
        actionPressed = false;
    }

    private static void advanceMacro() {

        if (runningMacro == null) {
            return;
        }

        if (waitTicks > 0) {

            waitTicks--;
            return;
        }

        // RELEASE PREVIOUS INPUT
        if (actionPressed) {

            if (activeInput != null) {

                KeyBinding.setKeyPressed(
                        activeInput,
                        false
                );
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

        // PRESS NEXT INPUT
        String action =
                runningMacro.actions.get(actionIndex);

        String[] parts = action.split(":", 2);

        if (parts.length != 2) {
            stopMacro();
            return;
        }

        try {

            int code = Integer.parseInt(parts[1]);

            boolean mouse = parts[0].equals("M");

            activeInput = (
                    mouse
                            ? InputUtil.Type.MOUSE
                            : InputUtil.Type.KEYSYM
            ).createFromCode(code);

            KeyBinding.setKeyPressed(
                    activeInput,
                    true
            );

            actionPressed = true;

        } catch (Exception e) {

            stopMacro();
        }
    }

    private static int delayTicks(MacroProfile macro) {

        // Minecraft client tick is approximately 50 ms.
        // Sub-tick timing cannot be guaranteed by this playback system.

        int min = Math.max(
                1,
                (int) Math.ceil(macro.minDelayMs / 50.0)
        );

        int max = Math.max(
                min,
                (int) Math.ceil(macro.maxDelayMs / 50.0)
        );

        if (macro.randomDelay) {

            return ThreadLocalRandom.current()
                    .nextInt(min, max + 1);
        }

        return min;
    }

    private static void stopMacro() {

        if (activeInput != null) {

            KeyBinding.setKeyPressed(
                    activeInput,
                    false
            );
        }

        activeInput = null;

        actionPressed = false;

        runningMacro = null;

        actionIndex = 0;
        waitTicks = 0;
    }

    // --------------------------------------------------
    // SAVE CONFIG
    // --------------------------------------------------

    private static void saveConfig() {

        Properties properties = new Properties();

        properties.setProperty(
                "gammaEnabled",
                Boolean.toString(gammaEnabled)
        );

        properties.setProperty(
                "macro.count",
                Integer.toString(MACROS.size())
        );

        for (int i = 0; i < MACROS.size(); i++) {

            MacroProfile macro = MACROS.get(i);

            String key = "macro." + i + ".";

            properties.setProperty(
                    key + "name",
                    macro.name
            );

            properties.setProperty(
                    key + "trigger",
                    Integer.toString(macro.triggerKey)
            );

            properties.setProperty(
                    key + "random",
                    Boolean.toString(macro.randomDelay)
            );

            properties.setProperty(
                    key + "min",
                    Double.toString(macro.minDelayMs)
            );

            properties.setProperty(
                    key + "max",
                    Double.toString(macro.maxDelayMs)
            );

            properties.setProperty(
                    key + "repeat",
                    Boolean.toString(macro.repeat)
            );

            properties.setProperty(
                    key + "actions",
                    String.join(",", macro.actions)
            );
        }

        try {

            Files.createDirectories(CONFIG.getParent());

            try (OutputStream out =
                         Files.newOutputStream(CONFIG)) {

                properties.store(
                        out,
                        "Gamma Utility Configuration"
                );
            }

        } catch (Exception e) {

            e.printStackTrace();
        }
    }

    // --------------------------------------------------
    // LOAD CONFIG
    // --------------------------------------------------

    private static void loadConfig() {

        if (!Files.exists(CONFIG)) {
            return;
        }

        Properties properties = new Properties();

        try (InputStream in =
                     Files.newInputStream(CONFIG)) {

            properties.load(in);

            gammaEnabled = Boolean.parseBoolean(
                    properties.getProperty(
                            "gammaEnabled",
                            "false"
                    )
            );

            int count = Math.max(
                    0,
                    Math.min(
                            100,
                            Integer.parseInt(
                                    properties.getProperty(
                                            "macro.count",
                                            "0"
                                    )
                            )
                    )
            );

            for (int i = 0; i < count; i++) {

                String key = "macro." + i + ".";

                MacroProfile macro = new MacroProfile(
                        properties.getProperty(
                                key + "name",
                                "Macro " + (i + 1)
                        )
                );

                macro.triggerKey = Integer.parseInt(
                        properties.getProperty(
                                key + "trigger",
                                "82"
                        )
                );

                macro.randomDelay = Boolean.parseBoolean(
                        properties.getProperty(
                                key + "random",
                                "false"
                        )
                );

                macro.minDelayMs = Math.max(
                        0.5,
                        Double.parseDouble(
                                properties.getProperty(
                                        key + "min",
                                        "150"
                                )
                        )
                );

                macro.maxDelayMs = Math.max(
                        macro.minDelayMs,
                        Double.parseDouble(
                                properties.getProperty(
                                        key + "max",
                                        "500"
                                )
                        )
                );

                macro.repeat = Boolean.parseBoolean(
                        properties.getProperty(
                                key + "repeat",
                                "false"
                        )
                );

                String actions = properties.getProperty(
                        key + "actions",
                        ""
                );

                if (!actions.isBlank()) {

                    for (String action : actions.split(",")) {

                        if (action.matches("[KM]:-?\\d+")) {

                            macro.actions.add(action);
                        }
                    }
                }

                MACROS.add(macro);
            }

        } catch (Exception e) {

            e.printStackTrace();
        }
    }

    // --------------------------------------------------
    // KEY NAMES
    // --------------------------------------------------

    private static String keyName(int code) {

        String name = GLFW.glfwGetKeyName(code, 0);

        if (name != null) {

            return name.toUpperCase();
        }

        return switch (code) {

            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LEFT SHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RIGHT SHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "LEFT CTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RIGHT CTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "LEFT ALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RIGHT ALT";
            case GLFW.GLFW_KEY_ENTER -> "ENTER";
            case GLFW.GLFW_KEY_ESCAPE -> "ESC";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_BACKSPACE -> "BACKSPACE";

            default -> "KEY " + code;
        };
    }

    // --------------------------------------------------
    // MACRO PROFILE
    // --------------------------------------------------

    private static final class MacroProfile {

        String name;

        int triggerKey = GLFW.GLFW_KEY_R;

        boolean randomDelay = false;

        double minDelayMs = 150.0;
        double maxDelayMs = 500.0;

        boolean repeat = false;

        boolean triggerWasDown = false;

        final List<String> actions = new ArrayList<>();

        MacroProfile(String name) {

            this.name = name;
        }
    }

    // --------------------------------------------------
    // MACRO STUDIO SCREEN
    // --------------------------------------------------

    private static final class MacroStudioScreen extends Screen {

        private static final int PURPLE = 0xFF9B35FF;
        private static final int BRIGHT = 0xFFE9D7FF;
        private static final int PANEL = 0xF20B0817;

        private MacroProfile editing;

        private boolean recording = false;
        private boolean waitingForTrigger = false;

        private TextFieldWidget nameField;
        private TextFieldWidget minField;
        private TextFieldWidget maxField;

        private String status = "READY // CREATE YOUR FIRST MACRO";

        private int panelX;
        private int panelY;
        private int panelW;
        private int panelH;

        private int recordX;
        private int recordY;
        private int recordW;
        private int recordH;

        MacroStudioScreen() {

            super(Text.literal("Gamma Utility - Macro Studio"));
        }

        // --------------------------------------------------
        // INITIALIZE GUI
        // --------------------------------------------------

        @Override
        protected void init() {

            clearChildren();

            panelW = Math.min(760, width - 32);

            panelH = editing == null ? 430 : 440;

            panelX = (width - panelW) / 2;
            panelY = (height - panelH) / 2;

            if (editing == null) {

                int y = panelY + 88;

                for (int i = 0; i < MACROS.size(); i++) {

                    final int index = i;

                    int cardY = y + i * 62;

                    addDrawableChild(
                            ButtonWidget.builder(
                                    Text.literal("EDIT"),
                                    b -> editMacro(MACROS.get(index))
                            ).dimensions(
                                    panelX + panelW - 164,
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
                                    panelX + panelW - 88,
                                    cardY + 12,
                                    76,
                                    26
                            ).build()
                    );
                }

                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("＋ CREATE MACRO"),
                                b -> {

                                    editing = new MacroProfile(
                                            "Macro " + (MACROS.size() + 1)
                                    );

                                    init();
                                }
                        ).dimensions(
                                panelX + 22,
                                panelY + panelH - 54,
                                panelW - 44,
                                36
                        ).build()
                );

            } else {

                int y = panelY + 78;

                nameField = new TextFieldWidget(
                        textRenderer,
                        panelX + 22,
                        y,
                        220,
                        22,
                        Text.literal("Macro name")
                );

                nameField.setMaxLength(32);
                nameField.setText(editing.name);

                addDrawableChild(nameField);

                // RECORDING BUTTON
                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal(
                                        recording
                                                ? "STOP RECORDING"
                                                : "START RECORDING"
                                ),
                                b -> {

                                    recording = !recording;

                                    status = recording
                                            ? "RECORDING // USE THE INPUT AREA"
                                            : "RECORDING STOPPED";

                                    b.setMessage(
                                            Text.literal(
                                                    recording
                                                            ? "STOP RECORDING"
                                                            : "START RECORDING"
                                            )
                                    );
                                }
                        ).dimensions(
                                panelX + 22,
                                y + 38,
                                170,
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
                                panelX + 204,
                                y + 38,
                                130,
                                28
                        ).build()
                );

                // INPUT RECORDING AREA
                recordX = panelX + 22;
                recordY = y + 78;
                recordW = panelW - 44;
                recordH = 72;

                // DELAY FIELDS
                minField = new TextFieldWidget(
                        textRenderer,
                        panelX + 22,
                        y + 188,
                        112,
                        22,
                        Text.literal("Minimum delay")
                );

                minField.setText(
                        Double.toString(editing.minDelayMs)
                );

                addDrawableChild(minField);

                maxField = new TextFieldWidget(
                        textRenderer,
                        panelX + 150,
                        y + 188,
                        112,
                        22,
                        Text.literal("Maximum delay")
                );

                maxField.setText(
                        Double.toString(editing.maxDelayMs)
                );

                addDrawableChild(maxField);

                // RANDOM / SINGLE
                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal(
                                        editing.randomDelay
                                                ? "SPEED: RANDOM"
                                                : "SPEED: SINGLE"
                                ),
                                b -> {

                                    editing.randomDelay =
                                            !editing.randomDelay;

                                    b.setMessage(
                                            Text.literal(
                                                    editing.randomDelay
                                                            ? "SPEED: RANDOM"
                                                            : "SPEED: SINGLE"
                                            )
                                    );
                                }
                        ).dimensions(
                                panelX + 286,
                                y + 185,
                                132,
                                28
                        ).build()
                );

                // REPEAT / ONCE
                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal(
                                        editing.repeat
                                                ? "REPEAT: ON"
                                                : "REPEAT: ONCE"
                                ),
                                b -> {

                                    editing.repeat = !editing.repeat;

                                    b.setMessage(
                                            Text.literal(
                                                    editing.repeat
                                                            ? "REPEAT: ON"
                                                            : "REPEAT: ONCE"
                                            )
                                    );
                                }
                        ).dimensions(
                                panelX + 430,
                                y + 185,
                                132,
                                28
                        ).build()
                );

                // ACTIVATION KEY
                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("SET ACTIVATION KEY"),
                                b -> {

                                    waitingForTrigger = true;

                                    recording = false;

                                    status = "PRESS A KEY FOR ACTIVATION";
                                }
                        ).dimensions(
                                panelX + 22,
                                y + 240,
                                220,
                                28
                        ).build()
                );

                // DONE
                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("DONE ✓"),
                                b -> finishEdit()
                        ).dimensions(
                                panelX + panelW - 164,
                                y + 240,
                                142,
                                30
                        ).build()
                );

                // CANCEL
                addDrawableChild(
                        ButtonWidget.builder(
                                Text.literal("CANCEL"),
                                b -> {

                                    recording = false;
                                    waitingForTrigger = false;

                                    editing = null;

                                    init();
                                }
                        ).dimensions(
                                panelX + panelW - 310,
                                y + 240,
                                132,
                                30
                        ).build()
                );
            }
        }

        // --------------------------------------------------
        // EDIT MACRO
        // --------------------------------------------------

        private void editMacro(MacroProfile macro) {

            editing = macro;

            recording = false;

            init();
        }

        // --------------------------------------------------
        // SAVE MACRO
        // --------------------------------------------------

        private void finishEdit() {

            try {

                recording = false;

                editing.name = nameField.getText().isBlank()
                        ? "Macro " + (MACROS.size() + 1)
                        : nameField.getText().trim();

                editing.minDelayMs = Math.max(
                        0.5,
                        Double.parseDouble(
                                minField.getText().trim()
                        )
                );

                editing.maxDelayMs = Math.max(
                        editing.minDelayMs,
                        Double.parseDouble(
                                maxField.getText().trim()
                        )
                );

                if (!MACROS.contains(editing)) {

                    MACROS.add(editing);
                }

                saveConfig();

                editing = null;

                status = "MACRO SAVED";

                init();

            } catch (NumberFormatException e) {

                status = "INVALID DELAY // ENTER NUMBERS";
            }
        }

        // --------------------------------------------------
        // KEYBOARD RECORDING
        // --------------------------------------------------

        @Override
        public boolean keyPressed(KeyInput input) {

            int key = input.key();

            if (waitingForTrigger) {

                if (key != GLFW.GLFW_KEY_ESCAPE) {

                    editing.triggerKey = key;

                    status = "ACTIVATION KEY // " + keyName(key);
                }

                waitingForTrigger = false;

                return true;
            }

            if (recording) {

                if (key == GLFW.GLFW_KEY_ESCAPE) {

                    recording = false;

                    status = "RECORDING STOPPED";

                    return true;
                }

                editing.actions.add("K:" + key);

                status = "KEY ADDED // " + keyName(key);

                return true;
            }

            if (key == GLFW.GLFW_KEY_ESCAPE) {

                if (editing != null) {

                    recording = false;

                    editing = null;

                    init();

                } else {

                    close();
                }

                return true;
            }

            return super.keyPressed(input);
        }

        // --------------------------------------------------
        // MOUSE RECORDING
        // --------------------------------------------------

        @Override
        public boolean mouseClicked(
                double mouseX,
                double mouseY,
                int button
        ) {

            if (recording
                    && editing != null
                    && mouseX >= recordX
                    && mouseX <= recordX + recordW
                    && mouseY >= recordY
                    && mouseY <= recordY + recordH) {

                editing.actions.add("M:" + button);

                status = button == GLFW.GLFW_MOUSE_BUTTON_LEFT
                        ? "LEFT CLICK ADDED"
                        : button == GLFW.GLFW_MOUSE_BUTTON_RIGHT
                        ? "RIGHT CLICK ADDED"
                        : "MOUSE BUTTON ADDED";

                return true;
            }

            return super.mouseClicked(
                    mouseX,
                    mouseY,
                    button
            );
        }

        // --------------------------------------------------
        // GUI RENDER
        // --------------------------------------------------

        @Override
        public void render(
                DrawContext c,
                int mouseX,
                int mouseY,
                float delta
        ) {

            c.fill(
                    0,
                    0,
                    width,
                    height,
                    0x99030610
            );

            int x = panelX;
            int y = panelY;
            int w = panelW;
            int h = panelH;

            // PANEL BORDER
            c.fill(
                    x - 2,
                    y - 2,
                    x + w + 2,
                    y + h + 2,
                    0xFF6E20D8
            );

            // PANEL BACKGROUND
            c.fill(
                    x,
                    y,
                    x + w,
                    y + h,
                    PANEL
            );

            // HEADER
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
                    Text.literal("MACRO STUDIO // CUSTOM INPUT SEQUENCES"),
                    x + 38,
                    y + 31,
                    0xFFB7A1D8
            );

            if (editing == null) {

                // MACRO LIST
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
                            Text.literal("No macros yet. Create your first macro below."),
                            x + 22,
                            y + 103,
                            BRIGHT
                    );

                } else {

                    for (int i = 0; i < MACROS.size(); i++) {

                        MacroProfile macro = MACROS.get(i);

                        int cy = y + 88 + i * 62;

                        if (cy > y + h - 60) {
                            break;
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
                                        (i + 1) + " // " + macro.name
                                ),
                                x + 34,
                                cy + 9,
                                BRIGHT
                        );

                        c.drawTextWithShadow(
                                textRenderer,
                                Text.literal(
                                        macro.actions.size()
                                                + " actions  •  "
                                                + keyName(macro.triggerKey)
                                                + "  •  "
                                                + (macro.repeat ? "REPEAT" : "ONCE")
                                ),
                                x + 34,
                                cy + 27,
                                0xFFB7A1D8
                        );
                    }
                }

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("＋ ADD ANOTHER MACRO"),
                        x + 22,
                        y + h - 43,
                        PURPLE
                );

            } else {

                // EDITOR HEADER
                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                "MACRO EDITOR // "
                                        + editing.actions.size()
                                        + " ACTIONS"
                        ),
                        x + 22,
                        y + 70,
                        PURPLE
                );

                // RECORDING AREA TITLE
                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("INPUT RECORDING AREA"),
                        x + 22,
                        y + 158,
                        0xFFB7A1D8
                );

                // RECORDING AREA
                c.fill(
                        recordX,
                        recordY,
                        recordX + recordW,
                        recordY + recordH,
                        0xFF171329
                );

                c.fill(
                        recordX,
                        recordY,
                        recordX + 3,
                        recordY + recordH,
                        recording ? 0xFF62E6A8 : PURPLE
                );

                String sequence = editing.actions.isEmpty()
                        ? "CLICK HERE AND PRESS YOUR INPUTS"
                        : String.join(
                                " + ",
                                editing.actions.stream()
                                        .map(MacroStudioScreen::formatAction)
                                        .toList()
                        );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(sequence),
                        recordX + 12,
                        recordY + 12,
                        BRIGHT
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                recording
                                        ? "● RECORDING ACTIVE"
                                        : "RECORDING INACTIVE"
                        ),
                        recordX + 12,
                        recordY + 43,
                        recording ? 0xFF62E6A8 : 0xFFB7A1D8
                );

                // DELAY LABELS
                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("MIN DELAY (MS)"),
                        x + 22,
                        y + 252,
                        0xFFB7A1D8
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal("MAX DELAY (MS)"),
                        x + 150,
                        y + 252,
                        0xFFB7A1D8
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                "MIN SETTING: 0.5 ms  •  TICK PLAYBACK: ABOUT 50 ms"
                        ),
                        x + 22,
                        y + 295,
                        0xFFB7A1D8
                );

                c.drawTextWithShadow(
                        textRenderer,
                        Text.literal(
                                "ACTIVATION: " + keyName(editing.triggerKey)
                        ),
                        x + 22,
                        y + 320,
                        BRIGHT
                );
            }

            c.drawTextWithShadow(
                    textRenderer,
                    Text.literal("STATUS // " + status),
                    x + 22,
                    y + h - 18,
                    0xFF62E6A8
            );

            super.render(
                    c,
                    mouseX,
                    mouseY,
                    delta
            );
        }

        // --------------------------------------------------
        // FORMAT ACTION
        // --------------------------------------------------

        private static String formatAction(String action) {

            String[] parts = action.split(":", 2);

            if (parts.length != 2) {
                return action;
            }

            int code = Integer.parseInt(parts[1]);

            if (parts[0].equals("M")) {

                return switch (code) {

                    case GLFW.GLFW_MOUSE_BUTTON_LEFT -> "LEFT CLICK";
                    case GLFW.GLFW_MOUSE_BUTTON_RIGHT -> "RIGHT CLICK";
                    case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> "MIDDLE CLICK";

                    default -> "MOUSE " + code;
                };
            }

            return keyName(code);
        }

        @Override
        public boolean shouldPause() {

            return false;
        }
    }
}
