# RankHomeCost (v1.3.0)

Lightweight, zero-NMS Paper companion plugin for **CMI** + **Vault** that scales `/home` teleport cost proportionally by player rank, with click-to-confirm chat prompts, free on-duty staff bypass, and one-time `/back` anti-bypass protection.

## Default Rank Prices (`config.yml`)

| Rank | `/home` Cost |
| :--- | :---: |
| **Peasant** | `⛃5.00` |
| **Citizen** | `⛃20.00` |
| **Merchant** | `⛃50.00` |
| **Enchanter** | `⛃100.00` |
| **Industrialist** | `⛃250.00` |
| **Tycoon** | `⛃500.00` |
| **On-Duty Staff** (`admin` / `moderator` or `rankhomecost.bypass`) | Free |

## Landowner `/home` Discount (15% Off)

- Players whose `/home` destination is inside their **own active, paid-up GriefDefender claim** receive **15% off** `/home` fees (`Peasant ⛃4.25` → `Tycoon ⛃425.00`).
- **Owner-only & paid-up:** Pauses immediately if the claim has any unpaid property tax debt or is frozen.
- Applies only to `/home` (not `/tpa` or `/tpahere`). Configure via `claim-home-discount:` in `config.yml`.

## Player Teleports (`/tpa`, `/tpahere`)

- Uses the **same rank ladder as `/home`** (Peasant `⛃5` → Tycoon `⛃500`).
- **The player who sends the request pays**, and only **when the request is accepted** — declined, expired, or ignored requests are free.
- Requests are cancelled up front if the sender can't afford the fee, and the fee is **refunded automatically** if the teleport doesn't actually happen (e.g. moved during warmup).
- On-duty staff are free. Configure via `player-teleport:` in `config.yml`.

## `/back` Anti-Bypass Protection

- **One-Time `/back` (`one-time-use: true`):** After a teleport (`/home`, `/warp lobby`, `/tpa`), `/back` can be used **once** and then immediately clears — preventing players from ping-ponging `/back` ↔ `/back` to bypass `/home` costs.
- **No Free `/spawn` → `/back` Loophole (`block-after-spawn: true`):** `/spawn` clears and does not save a `/back` location, while Lobby visits (`/warp lobby`) still allow one free `/back` return.
- On-duty staff (`admin` / `moderator` or `rankhomecost.bypass`) are unaffected.

## Commands

- `/homecost` — View the `/home` price ladder and your current cost.
- `/homecost reload` — Reload `config.yml` live (`rankhomecost.admin`).

## Building

```bash
node build.mjs
```
