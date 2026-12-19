# RankHomeCost (v1.1.0)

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
