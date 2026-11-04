package com.jobassistant.modules.aitools.api;

import java.util.List;

/** Bounded editing commands; the server rebuilds from the owned original. */
public record PhotoEdit(String size, String background, String outfit, double scale,
                        double x, double y, double rotation, double collar, int feather,
                        List<Stroke> edits, Crop crop) {
    public record Stroke(String kind, String mode, int x, int y, int radius) { }
    public record Crop(int x, int y, int width, int height) { }

    public boolean valid() {
        if (size == null || !List.of("one-inch", "two-inch").contains(size)
            || background == null || !List.of("FFFFFF", "438EDB", "D93025").contains(background)
            || outfit == null || !List.of("none", "dark-suit", "gray-suit").contains(outfit)
            || !between(scale, 60, 150) || !between(x, -30, 30) || !between(y, -30, 30)
            || !between(rotation, -10, 10) || !between(collar, 0, 100) || feather < 0 || feather > 3
            || edits == null || edits.size() > 1500 || crop == null) return false;
        if (crop.x < 0 || crop.y < 0 || crop.x > 840 || crop.y > 840 || crop.width < 100 || crop.height < 100 || crop.width > 840 || crop.height > 840
            || crop.x + crop.width > 840 || crop.y + crop.height > 840) return false;
        double ratio = size.equals("one-inch") ? 295.0/413 : 413.0/579;
        if (Math.abs(crop.width - crop.height*ratio) > 1.1) return false;
        return edits.stream().allMatch(s -> s != null && s.kind != null && List.of("brush", "region").contains(s.kind)
            && s.mode != null && List.of("erase", "restore").contains(s.mode)
            && s.x >= 0 && s.x < 840 && s.y >= 0 && s.y < 840 && s.radius >= 1 && s.radius <= 120);
    }
    private static boolean between(double n, double low, double high) { return Double.isFinite(n) && n >= low && n <= high; }
}
