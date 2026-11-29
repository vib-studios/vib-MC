package net.vibmc.world;

public class TimeSystem {
    private volatile long timeOfDay;

    public TimeSystem() {
        this.timeOfDay = 6000;
    }

    public void tick() {
        timeOfDay = (timeOfDay + 1) % 24000;
    }

    public void setTimeOfDay(long time) {
        this.timeOfDay = ((time % 24000) + 24000) % 24000;
    }

    public void addTime(long ticks) {
        long base = Math.floorMod(timeOfDay, 24000L);
        long delta = Math.floorMod(ticks, 24000L);
        setTimeOfDay(base + delta);
    }

    public String phase() {
        if (timeOfDay < 12000) {
            return "day";
        }
        if (timeOfDay < 13000) {
            return "sunset";
        }
        if (timeOfDay < 23000) {
            return "night";
        }
        return "sunrise";
    }

    public long timeOfDay() {
        return timeOfDay;
    }
}
