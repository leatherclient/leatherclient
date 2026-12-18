package com.leatherclient.bridge;

import net.minecraft.client.option.KeyBinding;

public class KeyBindCompat {

    public static int mapGlfwToLwjgl2(int key) {
        switch (key) {
            case 344: return 54;  // GLFW_KEY_RIGHT_SHIFT -> Keyboard.KEY_RSHIFT
            case 340: return 42;  // GLFW_KEY_LEFT_SHIFT -> Keyboard.KEY_LSHIFT
            case 345: return 157; // GLFW_KEY_RIGHT_CONTROL -> Keyboard.KEY_RCONTROL
            case 341: return 29;  // GLFW_KEY_LEFT_CONTROL -> Keyboard.KEY_LCONTROL
            case 346: return 184; // GLFW_KEY_RIGHT_ALT -> Keyboard.KEY_RMENU
            case 342: return 56;  // GLFW_KEY_LEFT_ALT -> Keyboard.KEY_LMENU
            case 256: return 1;   // GLFW_KEY_ESCAPE -> Keyboard.KEY_ESCAPE
            case 257: return 28;  // GLFW_KEY_ENTER -> Keyboard.KEY_RETURN
            case 258: return 15;  // GLFW_KEY_TAB -> Keyboard.KEY_TAB
            case 259: return 14;  // GLFW_KEY_BACKSPACE -> Keyboard.KEY_BACK
            case 32:  return 57;  // GLFW_KEY_SPACE -> Keyboard.KEY_SPACE
            case 65:  return 30;  // GLFW_KEY_A -> Keyboard.KEY_A
            case 66:  return 48;  // GLFW_KEY_B -> Keyboard.KEY_B
            case 67:  return 46;  // GLFW_KEY_C -> Keyboard.KEY_C
            case 68:  return 32;  // GLFW_KEY_D -> Keyboard.KEY_D
            case 69:  return 18;  // GLFW_KEY_E -> Keyboard.KEY_E
            case 70:  return 33;  // GLFW_KEY_F -> Keyboard.KEY_F
            case 71:  return 34;  // GLFW_KEY_G -> Keyboard.KEY_G
            case 72:  return 35;  // GLFW_KEY_H -> Keyboard.KEY_H
            case 73:  return 23;  // GLFW_KEY_I -> Keyboard.KEY_I
            case 74:  return 36;  // GLFW_KEY_J -> Keyboard.KEY_J
            case 75:  return 37;  // GLFW_KEY_K -> Keyboard.KEY_K
            case 76:  return 38;  // GLFW_KEY_L -> Keyboard.KEY_L
            case 77:  return 50;  // GLFW_KEY_M -> Keyboard.KEY_M
            case 78:  return 49;  // GLFW_KEY_N -> Keyboard.KEY_N
            case 79:  return 24;  // GLFW_KEY_O -> Keyboard.KEY_O
            case 80:  return 25;  // GLFW_KEY_P -> Keyboard.KEY_P
            case 81:  return 16;  // GLFW_KEY_Q -> Keyboard.KEY_Q
            case 82:  return 19;  // GLFW_KEY_R -> Keyboard.KEY_R
            case 83:  return 31;  // GLFW_KEY_S -> Keyboard.KEY_S
            case 84:  return 20;  // GLFW_KEY_T -> Keyboard.KEY_T
            case 85:  return 22;  // GLFW_KEY_U -> Keyboard.KEY_U
            case 86:  return 47;  // GLFW_KEY_V -> Keyboard.KEY_V
            case 87:  return 17;  // GLFW_KEY_W -> Keyboard.KEY_W
            case 88:  return 45;  // GLFW_KEY_X -> Keyboard.KEY_X
            case 89:  return 21;  // GLFW_KEY_Y -> Keyboard.KEY_Y
            case 90:  return 44;  // GLFW_KEY_Z -> Keyboard.KEY_Z
            case 265: return 200; // GLFW_KEY_UP -> Keyboard.KEY_UP
            case 264: return 208; // GLFW_KEY_DOWN -> Keyboard.KEY_DOWN
            case 263: return 203; // GLFW_KEY_LEFT -> Keyboard.KEY_LEFT
            case 262: return 205; // GLFW_KEY_RIGHT -> Keyboard.KEY_RIGHT
            default: return key;
        }
    }

    public static int mapLwjgl2ToGlfw(int key) {
        switch (key) {
            case 54:  return 344; // Keyboard.KEY_RSHIFT -> GLFW_KEY_RIGHT_SHIFT
            case 42:  return 340; // Keyboard.KEY_LSHIFT -> GLFW_KEY_LEFT_SHIFT
            case 157: return 345; // Keyboard.KEY_RCONTROL -> GLFW_KEY_RIGHT_CONTROL
            case 29:  return 341; // Keyboard.KEY_LCONTROL -> GLFW_KEY_LEFT_CONTROL
            case 184: return 346; // Keyboard.KEY_RMENU -> GLFW_KEY_RIGHT_ALT
            case 56:  return 342; // Keyboard.KEY_LMENU -> GLFW_KEY_LEFT_ALT
            case 1:   return 256; // Keyboard.KEY_ESCAPE -> GLFW_KEY_ESCAPE
            case 28:  return 257; // Keyboard.KEY_RETURN -> GLFW_KEY_ENTER
            case 15:  return 258; // Keyboard.KEY_TAB -> GLFW_KEY_TAB
            case 14:  return 259; // Keyboard.KEY_BACK -> GLFW_KEY_BACKSPACE
            case 211: return 261; // Keyboard.KEY_DELETE -> GLFW_KEY_DELETE
            case 57:  return 32;  // Keyboard.KEY_SPACE -> GLFW_KEY_SPACE
            case 30:  return 65;  // Keyboard.KEY_A -> GLFW_KEY_A
            case 48:  return 66;  // Keyboard.KEY_B -> GLFW_KEY_B
            case 46:  return 67;  // Keyboard.KEY_C -> GLFW_KEY_C
            case 32:  return 68;  // Keyboard.KEY_D -> GLFW_KEY_D
            case 18:  return 69;  // Keyboard.KEY_E -> GLFW_KEY_E
            case 33:  return 70;  // Keyboard.KEY_F -> GLFW_KEY_F
            case 34:  return 71;  // Keyboard.KEY_G -> GLFW_KEY_G
            case 35:  return 72;  // Keyboard.KEY_H -> GLFW_KEY_H
            case 23:  return 73;  // Keyboard.KEY_I -> GLFW_KEY_I
            case 36:  return 74;  // Keyboard.KEY_J -> GLFW_KEY_J
            case 37:  return 75;  // Keyboard.KEY_K -> GLFW_KEY_K
            case 38:  return 76;  // Keyboard.KEY_L -> GLFW_KEY_L
            case 50:  return 77;  // Keyboard.KEY_M -> GLFW_KEY_M
            case 49:  return 78;  // Keyboard.KEY_N -> GLFW_KEY_N
            case 24:  return 79;  // Keyboard.KEY_O -> GLFW_KEY_O
            case 25:  return 80;  // Keyboard.KEY_P -> GLFW_KEY_P
            case 16:  return 81;  // Keyboard.KEY_Q -> GLFW_KEY_Q
            case 19:  return 82;  // Keyboard.KEY_R -> GLFW_KEY_R
            case 31:  return 83;  // Keyboard.KEY_S -> GLFW_KEY_S
            case 20:  return 84;  // Keyboard.KEY_T -> GLFW_KEY_T
            case 22:  return 85;  // Keyboard.KEY_U -> GLFW_KEY_U
            case 47:  return 86;  // Keyboard.KEY_V -> GLFW_KEY_V
            case 17:  return 87;  // Keyboard.KEY_W -> GLFW_KEY_W
            case 45:  return 88;  // Keyboard.KEY_X -> GLFW_KEY_X
            case 21:  return 89;  // Keyboard.KEY_Y -> GLFW_KEY_Y
            case 44:  return 90;  // Keyboard.KEY_Z -> GLFW_KEY_Z
            case 200: return 265; // Keyboard.KEY_UP -> GLFW_KEY_UP
            case 208: return 264; // Keyboard.KEY_DOWN -> GLFW_KEY_DOWN
            case 203: return 263; // Keyboard.KEY_LEFT -> GLFW_KEY_LEFT
            case 205: return 262; // Keyboard.KEY_RIGHT -> GLFW_KEY_RIGHT
            default: return key;
        }
    }

    public static KeyBinding register(String name, int key, String category) {
        return new KeyBinding(name, mapGlfwToLwjgl2(key), category);
    }

    public static boolean isPressed(Object keyBinding) {
        if (keyBinding == null) return false;
        try {
            if (keyBinding instanceof KeyBinding) {
                return ((KeyBinding) keyBinding).isPressed();
            }
            for (java.lang.reflect.Field f : keyBinding.getClass().getDeclaredFields()) {
                if (f.getName().toLowerCase().contains("pressed") && f.getType() == boolean.class) {
                    f.setAccessible(true);
                    return f.getBoolean(keyBinding);
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean wasPressed(Object keyBinding) {
        if (keyBinding == null) return false;
        try {
            if (keyBinding instanceof KeyBinding) {
                return ((KeyBinding) keyBinding).wasPressed();
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
