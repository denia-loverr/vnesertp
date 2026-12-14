# vnesertp

Random teleportation for Paper and Folia with asynchronous chunk loading, terrain checks and a shared cooldown.

Build with Java 25 and `gradle build`. Copy `build/libs/vnesertp-1.0.jar` into `plugins/` and start the server. Match the world names in `config.yml` to your server.

| Command | Destination | Default X/Z range |
| --- | --- | --- |
| `/rtp` or `/rtp overworld` | Overworld | ±50,000 |
| `/rtp nether` | Nether, below the roof | ±6,000 |
| `/rtp end` | End islands | ±50,000 |

The 30-second cooldown starts after successful teleportation. Grant `rtp.cooldown.bypass` to skip it.

[MIT License](LICENSE)
