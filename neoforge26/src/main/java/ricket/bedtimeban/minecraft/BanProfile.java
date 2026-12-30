package ricket.bedtimeban.minecraft;

import java.util.UUID;
import net.minecraft.server.players.NameAndId;

final class BanProfile {
  private BanProfile() {}

  static NameAndId of(UUID id, String name) {
    return new NameAndId(id, name);
  }
}
