package ricket.bedtimeban.core.model;

public final class BanDurationPolicy {
  public static final int MIN_HOURS = 4;
  public static final int MAX_HOURS = 12;
  public static final int DEFAULT_HOURS = 8;

  private BanDurationPolicy() {}

  public static boolean isValid(int hours) {
    return hours >= MIN_HOURS && hours <= MAX_HOURS;
  }

  public static void requireValid(int hours) {
    if (!isValid(hours)) {
      throw new IllegalArgumentException(
          "Ban duration must be between " + MIN_HOURS + " and " + MAX_HOURS + " hours");
    }
  }
}
