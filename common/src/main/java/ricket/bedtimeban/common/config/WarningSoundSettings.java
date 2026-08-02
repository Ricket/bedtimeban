package ricket.bedtimeban.common.config;

public record WarningSoundSettings(String soundName, float volume, float pitch) {
    public boolean enabled() {
        return !soundName.isEmpty();
    }
}
