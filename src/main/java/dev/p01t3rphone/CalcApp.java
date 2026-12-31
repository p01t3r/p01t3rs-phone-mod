package dev.p01t3rphone;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** A calculator laid out like a phone's: display on top, a 4-column button grid, operators in the accent colour. */
final class CalcApp {
    private static String display = "0";
    private static BigDecimal acc;        // left side of the pending operation
    private static char op;               // pending operator, 0 for none
    private static boolean fresh = true;  // next digit starts a new number
    private static boolean entered;       // % or +/- made the shown number the next one to use
    private static boolean error;

    private static final String[][] KEYS = {
            {"C", "+/-", "%", "/"},
            {"7", "8", "9", "x"},
            {"4", "5", "6", "-"},
            {"1", "2", "3", "+"},
            {"0", "", ".", "="}};

    private CalcApp() {
    }

    private static BigDecimal value() {
        try {
            return new BigDecimal(display);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static String format(BigDecimal v) {
        v = v.round(new MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros();
        String s = v.abs().compareTo(new BigDecimal("1e10")) >= 0 || (v.signum() != 0 && v.abs().compareTo(new BigDecimal("1e-6")) < 0)
                ? v.toString() : v.toPlainString();
        return s.equals("-0") ? "0" : s;
    }

    private static BigDecimal apply(BigDecimal a, char o, BigDecimal b) {
        return switch (o) {
            case '+' -> a.add(b);
            case '-' -> a.subtract(b);
            case 'x' -> a.multiply(b);
            case '/' -> {
                if (b.signum() == 0) throw new ArithmeticException("divide by zero");
                yield a.divide(b, MathContext.DECIMAL64);
            }
            default -> b;
        };
    }

    static void press(String k) {
        if (error && !k.equals("C")) return;
        boolean had = entered;
        entered = false;
        switch (k) {
            case "C" -> {
                display = "0";
                acc = null;
                op = 0;
                fresh = true;
                error = false;
            }
            case "+/-" -> {
                if (!display.equals("0")) display = display.startsWith("-") ? display.substring(1) : "-" + display;
                entered = fresh;
            }
            case "%" -> {
                BigDecimal part = value().divide(BigDecimal.valueOf(100), MathContext.DECIMAL64);
                if (acc != null && (op == '+' || op == '-')) part = acc.multiply(part);   // 50 + 10% is 10% of 50 more
                display = format(part);
                fresh = entered = true;
            }
            case "." -> {
                if (fresh) {
                    display = "0.";
                    fresh = false;
                } else if (!display.contains(".") && display.length() < 12) {
                    display += ".";
                }
            }
            case "+", "-", "x", "/" -> {
                calculate(had);
                if (error) return;
                acc = value();
                op = k.charAt(0);
                fresh = true;
            }
            case "=" -> {
                calculate(had);
                op = 0;
                acc = null;
                fresh = true;
            }
            default -> {   // digit
                if (fresh) {
                    display = k;
                    fresh = false;
                } else if (display.replace("-", "").replace(".", "").length() < 12) {
                    display = display.equals("0") ? k : display.equals("-0") ? "-" + k : display + k;
                }
            }
        }
    }

    private static void calculate(boolean had) {
        if (op == 0 || acc == null || fresh && !had) return;
        try {
            display = format(apply(acc, op, value()));
        } catch (ArithmeticException e) {
            display = "Error";
            error = true;
        }
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, 0xFF000000, 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);

        float pad = 4, gap = 3;
        float bw = (W - pad * 2 - gap * 3) / 4F;
        float bh = Math.round(Math.min(bw, Math.min(16, (H - 40 - gap * 4) / 5F)));   // sideways there's less height
        float gridH = bh * 5 + gap * 4;
        float gy = H - 4 - gridH;

        // display: right-aligned, as big as fits
        String d = display;
        int scale = c.width(d) * 2 <= W - 10 ? 2 : 1;
        if (c.width(d) * scale > W - 10) d = PhoneUI.fit(c, d, W - 10);
        float dy = gy - 6 - 8 * scale;
        c.glyphs(d, W - 5 - c.width(d) * scale, dy, 0xFFFFFFFF, scale, 3);
        if (op != 0 && acc != null) {
            String pending = PhoneUI.fit(c, format(acc) + " " + op, W - 10);
            c.glyphs(pending, W - 5 - c.width(pending), dy - 11, 0xFF8C8C94, 1, 3);
        }

        for (int r = 0; r < 5; r++) {
            for (int col = 0; col < 4; col++) {
                String k = KEYS[r][col];
                if (k.isEmpty()) continue;
                float x0 = Math.round(pad + col * (bw + gap)), y0 = Math.round(gy + r * (bh + gap));
                float x1 = x0 + Math.round(bw);
                if (k.equals("0")) x1 = Math.round(pad + 2 * bw + gap);   // wide zero
                boolean opKey = "/x-+=".contains(k);
                boolean top = r == 0 && col < 3;
                boolean on = opKey && op == k.charAt(0) && fresh;
                int fg = on ? Theme.accent : top ? 0xFF000000 : 0xFFFFFFFF;
                boolean hot = PhoneUI.hover(x0, y0, x1, y0 + bh);
                // the button template stretched to size (edges kept); operator and top-row keys get a coloured face
                c.slice(Tex.CALC_BUTTON, 8, 8, 0, 0, 8, 8, 1, 1, 1, 1, x0, y0, x1, y0 + bh, 1, hot ? 0xFFFFFFFF : 0xFFE0E0E0, 1);
                if (opKey || top) {
                    int face = opKey ? (on ? 0xFFFFFFFF : Theme.accent) : 0xFFA5A5A5;
                    if (hot) face = Canvas.lerp(face, 0xFFFFFFFF, 0.2F);
                    c.fill(x0 + 1, y0 + 1, x1 - 1, y0 + bh - 1, face, 2);
                }
                String label = k.equals("/") ? "÷" : k.equals("x") ? "×" : k.equals("-") ? "−" : k;
                c.glyphs(label, Math.round(x0 + (x1 - x0 - c.width(label)) / 2F), Math.round(y0 + (bh - 8) / 2F), fg, 1, 3);
                c.hit(x0, y0, x1, y0 + bh, p -> press(k));
            }
        }
    }
}
