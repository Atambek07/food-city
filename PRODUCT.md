# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Primary: **the guest on their own phone** — at a table after scanning the table QR in a busy, noisy food hall, or at home ordering delivery or booking a table. Short sessions, no registration, one hand, often weak mobile internet. Kyrgyz is the main language, Russian equally supported. Contested design decisions are settled in the guest's favour.

Secondary, each with its own working tool (from ТЗ §4):
- Waiter — phone, one hand, on the move, noisy hall.
- Cook / bartender — kitchen or bar screen (tablet, TV), read from 1–2 m, hands busy or greasy; dark theme.
- Cashier-operator — PC or tablet at the till; accuracy, phone orders.
- Hall administrator and per-floor administrator — tablet or PC; overview of floors, bookings, alerts, tasks.
- Venue manager — PC; menu, hours, venue report.
- Owner / general manager — PC and phone; staff, prices, money, analytics.
- Order board — 1080p TV, readable from 5 m.

## Product Purpose

Food City RMS is the single digital system of the Food City food hall in Bishkek: guests, waiters, kitchens, cashier, administration, booking and delivery work on the same data, synchronised in real time. It helps staff rather than replacing them. Success: a guest at the table knows what is happening with their food without calling anyone; staff see problems before guests complain; no order or payment is lost or duplicated when the network drops.

## Positioning

The digital face of one specific place: the largest halal food hall in Bishkek, open around the clock, with KESE Чайкана (national cuisine), Tez Tez Pizza and one drinks menu across three floors. Classic table service: the waiter takes the order; the guest's phone is for viewing the menu, following their own visit, calling the waiter and asking for the bill — not for ordering at the table.

## Operating Context

- Building: 3 floors. Floor 1 and 2 — KESE Чайкана (24/7), floor 2 is a large hall for events (≈78 tables). Floor 3 — Tez Tez Pizza (10:00–00:00) and a kids' area. A bar with the shared drinks menu on every floor.
- Guest channels: table QR (`/t/{qr}`) — view menu, visit status with ETA per dish, call waiter, ask for bill, leave a wish; website from the phone — **delivery and booking only** (no ordering for the table, pickup or pre-order from the phone; those go through the waiter or the cashier). Venue tablet — menu display only.
- Delivery: minimum order 1000 som, free from 1000 som; Glovo / Yandex orders are registered at the till.
- One bill is split per venue (two receipts). No service or packaging charges.
- Time zone Asia/Bishkek, business day starts 05:00. Currency KGS, money computed only on the server.

## Capabilities and Constraints

- Stack in place: React 19, Vite, TypeScript, Tailwind 4, TanStack Query, i18n `src/i18n/{ru,kg}.json`, PWA; backend Spring Boot (core-service, order-service), STOMP for live updates.
- Kyrgyz and Russian fully, interface and menu; Kyrgyz strings run longer — layouts must survive them.
- Unstable network: a result not confirmed by the server is never shown as success; retries are safe (idempotency keys).
- Performance target for the public site: home < 1 s on 4G; LCP ≤ 2.5 s, INP ≤ 200 ms, CLS ≤ 0.1 (do not claim without measurements).
- Removed by the owner on 2026-12-29: promo codes and loyalty points (do not reintroduce in UI).
- Real floor plans are not known yet: DEMO tables are marked as demonstration.
- Undecided (⚠ in docs): aggregator commission; exact table layouts of floors 1 and 3; bar hours of floor 3.

## Brand Commitments

- Name: Food City (ФУДСИТИ). Venues keep their own names: KESE Чайкана, Tez Tez Pizza, Напитки.
- Claims confirmed by the owner and allowed in guest copy: «самый большой халал фуд-холл в городе», «100 % халал», «24/7» (KESE and drinks; Tez Tez Pizza 10:00–00:00), «дешевле, чем готовить самому».
- Venue logos are not copied; text plates and own line icons instead (design brief v2).
- Visual rules live in the design brief `СРС/design/BRIEF_v2.md` (outside the repo) and will be recorded in DESIGN.md.

## Evidence on Hand

- Real menus with names and prices: `СРС/research/menu/*.jpg` (outside the repo), seeded into the database.
- Rating 2GIS 4.6 with ~2600 reviews (as of 2026-12-20) — may be cited with the date.
- No real dish or venue photos yet. Owner's decision (2026-12-29): generated example photos in one style (`seed/photos`), always captioned «Фото для примера» in the dish card; a photo the manager uploads replaces the example. Never present a stock or generated photo as the real dish.
- No testimonials, press or customer quotes: do not invent them.

## Product Principles

1. The guest's phone answers "when?" before the guest has to ask a person.
2. Never pretend: show only what the server confirmed; say plainly when there is no connection and what to do instead.
3. Every role gets a tool shaped for its scene — one hand on the move, greasy hands at 1–2 m, a till that must be exact, a TV at 5 m.
4. Kyrgyz first, Russian equal: no screen is done until it works in both.
5. Problems surface to staff before they reach the guest.

## Accessibility & Inclusion

Target WCAG 2.2 AA (ТЗ §7, §13): text contrast ≥ 4.5:1, touch targets ≥ 44 px, status never by colour alone, keyboard focus visible on every theme, reduced motion respected.
