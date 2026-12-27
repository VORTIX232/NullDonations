# NullDonations 1.1.0

A Paper 1.21.11 donation and giveaway plugin. Requires Java 21, Paper 1.21.11, Vault, and an economy provider (for example EssentialsX + EssentialsX Economy).

## Important payment integration note
Vault does not expose a universal successful `/pay` event. This plugin therefore provides `/donate <amount>` and performs exactly one Vault withdrawal from the donor and one deposit to the configured recipient. It does **not** monitor or parse chat messages from another plugin's `/pay`, and does not charge a player twice. If you need `/pay <recipient> <amount>` tracking, a dedicated adapter for the exact economy/pay plugin and its verified API/event is required.

## Build
Install Maven and JDK 21, then run `mvn clean test package`. Output: `target/NullDonations-1.1.0.jar`.

## Install
1. Install Paper 1.21.11 and Java 21.
2. Install Vault and a Vault-compatible economy plugin.
3. Copy the built JAR into `plugins/` and restart.
4. Edit `plugins/NullDonations/config.yml`; set `settings.recipient` to the exact existing Minecraft account name.
5. Restart or run `/nd reload`.

## Commands
- `/donate <amount>` — make a tracked donation through Vault.
- `/nd` or `/nd menu` — admin GUI.
- `/nd toggle` — pause/resume donations.
- `/nd reload` — reload config.
- `/nd history` — latest 10 donation rows.
- `/nd create <prize> <minutes> <winners>` — create a giveaway.
- `/nd enter <id-prefix>` — enter for free.
- `/nd end <id-prefix>` — end and randomly select winners.
- `/nd cancel <id-prefix>` — cancel a giveaway.

## Permissions
- `nulldonations.donate` (default true)
- `nulldonations.giveaway` (default true; entry permission can be configured)
- `nulldonations.admin` (default op)
- `nulldonations.history` (default op)
- `nulldonations.notify` (used when notifications.audience is PERMISSION)

## Data and backups
`plugins/NullDonations/donations.csv` stores successful transactions; `giveaways.yml` stores active giveaway entries. Back up the entire plugin folder before updates. No credentials or external service secrets are used.

## Current scope / limitations
- Giveaways are persisted and entries are unique. They are drawn when an admin runs `/nd end`; expired giveaways are not auto-ended.
- The GUI provides pause/resume, reload, and history access; detailed giveaway creation remains command-driven.
- `minimum-playtime-minutes` is reserved for a future playtime-provider integration and is not enforced in this release.
- Donation stats/export, deletion confirmation workflow, and full bilingual locale packs are not yet implemented.
