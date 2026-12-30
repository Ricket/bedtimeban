package ricket.bedtimeban.minecraft;

import com.mojang.authlib.GameProfile;
import java.util.UUID;

final class BanProfile {
  private BanProfile() {}

  static GameProfile of(UUID id, String name) {
    return new GameProfile(id, name);
  }
}
