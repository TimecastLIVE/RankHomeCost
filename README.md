# RankHomeCost (v1.0.0)

Lightweight, zero-NMS Paper companion plugin for **CMI** + **Vault** that scales `/home` teleport cost proportionally by player rank, with click-to-confirm chat prompts and free on-duty staff bypass.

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

## Commands

- `/homecost` — View the `/home` price ladder and your current cost.
- `/homecost reload` — Reload `config.yml` live (`rankhomecost.admin`).

## Building

```bash
node build.mjs
```
