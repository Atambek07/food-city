---
name: Food City
description: Цифровая система фуд-холла Food City — гость, зал, кухня, касса на одних данных
colors:
  bordeaux: "#761e37"
  bordeaux-deep: "#5e1229"
  peach: "#fcddc8"
  cream: "#fdf1ea"
  ink: "#2e1a1f"
  muted: "#6e5a5f"
  white: "#ffffff"
  night: "#1a1214"
  night-card: "#2a1f22"
  status-new: "#ede4e0"
  status-new-ink: "#4a3a3e"
  status-cooking: "#fcebc7"
  status-cooking-ink: "#7a4a00"
  status-ready: "#d8f0e0"
  status-ready-ink: "#1e5e37"
  status-cancel: "#f8dad7"
  status-cancel-ink: "#8e1f17"
  kese-accent: "#b5651d"
typography:
  ticket:
    fontFamily: "Noto Sans, Roboto, Segoe UI, system-ui, sans-serif"
    fontSize: "3.75rem"
    fontWeight: 600
    lineHeight: 1
    letterSpacing: "-0.025em"
    fontFeature: "tnum"
  headline:
    fontFamily: "Noto Sans, Roboto, Segoe UI, system-ui, sans-serif"
    fontSize: "1.875rem"
    fontWeight: 600
    lineHeight: 1.25
    letterSpacing: "-0.025em"
  title:
    fontFamily: "Noto Sans, Roboto, Segoe UI, system-ui, sans-serif"
    fontSize: "1.125rem"
    fontWeight: 600
    lineHeight: 1.4
  body:
    fontFamily: "Noto Sans, Roboto, Segoe UI, system-ui, sans-serif"
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.5
  label:
    fontFamily: "Noto Sans, Roboto, Segoe UI, system-ui, sans-serif"
    fontSize: "0.875rem"
    fontWeight: 500
    lineHeight: 1.4
rounded:
  sm: "6px"
  control: "12px"
  card: "16px"
  pill: "9999px"
spacing:
  unit: "4px"
  gap: "8px"
  inset: "16px"
  card: "20px"
  section: "24px"
components:
  button-primary:
    backgroundColor: "{colors.bordeaux}"
    textColor: "{colors.cream}"
    rounded: "{rounded.control}"
    padding: "0 16px"
    height: "44px"
  button-primary-hover:
    backgroundColor: "{colors.bordeaux-deep}"
  button-secondary:
    backgroundColor: "{colors.status-new}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    padding: "0 16px"
    height: "44px"
  button-ok:
    backgroundColor: "{colors.status-ready-ink}"
    textColor: "{colors.white}"
    rounded: "{rounded.control}"
    height: "44px"
  button-danger:
    backgroundColor: "{colors.status-cancel-ink}"
    textColor: "{colors.white}"
    rounded: "{rounded.control}"
    height: "44px"
  field:
    backgroundColor: "{colors.white}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    padding: "8px 12px"
    height: "44px"
  card:
    backgroundColor: "{colors.white}"
    rounded: "{rounded.card}"
    padding: "20px"
  chip-status-cooking:
    backgroundColor: "{colors.status-cooking}"
    textColor: "{colors.status-cooking-ink}"
    rounded: "{rounded.pill}"
    padding: "4px 12px"
  staff-header:
    backgroundColor: "{colors.bordeaux}"
    textColor: "{colors.cream}"
    padding: "8px 16px"
  kitchen-card:
    backgroundColor: "{colors.night-card}"
    textColor: "{colors.cream}"
    rounded: "{rounded.card}"
---

# Design System: Food City

## Overview

**Creative North Star: "Дасторкон и талон"**

Food City looks like its own hall, not like a delivery app. The ground is a warm cream tablecloth (дасторкон); bordeaux is the stamp of the house, used where the house speaks — the main action, the header, the table number. Numbers people wait on — table, order, sum, time — are set like a ticket or a receipt: large, tabular, framed the way the FOOD CITY wordmark is framed. Venue character (KESE, Tez Tez Pizza) appears only on that venue's own pages.

Density follows the scene, not the role's status. The guest's phone gets air and one obvious next step. Working screens (waiter, kitchen, till, hall) are tools: tight groups, large targets, status in words first and colour second. The kitchen runs in a dark theme because the screen is read from 1–2 m in a bright, busy room.

Rejected: purple or blue "app" gradients, glow, emoji as icons, glossy blobs, stock food photos posing as real dishes, decorative grid backgrounds on working screens, generic Tailwind pastel palettes for status.

**Key Characteristics:**
- Warm cream ground, white cards, bordeaux as the single house colour.
- Ticket numerals: tabular, heavy, framed.
- Flat and tonal: depth from white-on-cream and status tints, not shadows.
- Confident, tactile controls: filled, ≥ 44 px, react on press.
- Status always readable as text; the status palette is shared by every screen.

## Colors

One house colour, a warm neutral ground, and a fixed status palette.

### Primary
- **Bordeaux Stamp** (#761e37): the main action on a screen, the staff header, the table number, brand text. Deep variant (#5e1229) on hover and pressed.

### Neutral
- **Cream Tablecloth** (#fdf1ea): the page ground everywhere outside the kitchen.
- **Peach Plate** (#fcddc8): soft emphasis — guest header, selected row, loading placeholders.
- **White Card** (#ffffff): cards, fields, dialogs.
- **Ink** (#2e1a1f): body text and headings. **Muted Ink** (#6e5a5f): secondary text (5.8:1 on cream, 6.4:1 on white).
- **Night** (#1a1214) and **Night Card** (#2a1f22): kitchen ground and cards; cream text on them.

### Status (shared by guest, waiter, kitchen, till, hall)
- **New** (#ede4e0 / ink #4a3a3e), **Cooking** (#fcebc7 / #7a4a00), **Ready** (#d8f0e0 / #1e5e37), **Cancel/Problem** (#f8dad7 / #8e1f17). Each pair passes 6:1 or better.

### Venue accents (venue pages only)
- **KESE Copper** (#b5651d): decorative accent on KESE pages. It fails 4.5:1 as text on cream (3.9:1) and on white (4.3:1).
- Brief v2 intends full venue schemes — KESE dark (#620a29 ground, #f3ddd0 lines), Tez Tez light (#e9cbb6 ground, #751f37 plates). Not implemented yet; when built they stay on the venue's own pages.

**The One Stamp Rule.** Bordeaux marks one primary action per screen region. A second filled bordeaux button next to the first is a hierarchy bug.

**The Copper Is Not Ink Rule.** Venue accents never carry body or link text on light grounds; use ink or bordeaux for text and keep the accent for icons, rules and fills ≥ 3:1.

**The Status Speaks Rule.** Status colour is never the only signal: every tinted chip, tile or row also says its status in words.

## Typography

**Body and display:** Noto Sans (fallback Roboto, Segoe UI, system-ui). Chosen over Manrope from brief v2 because it carries the Kyrgyz letters ң, ө, ү natively; this is a confirmed deviation.

**Character:** one sturdy humanist sans; hierarchy from weight and size, never from colour.

### Hierarchy
- **Ticket** (600, 3.75rem, line-height 1, −0.025em, tabular): table number, order number on the board and status screens.
- **Headline** (600, 1.875rem, 1.25, −0.025em): screen title (venue name, «Ваш заказ» on large screens).
- **Title** (600, 1.125rem): card and section headings.
- **Body** (400, 1rem, 1.5): everything readable; measure ≤ 70ch on wide screens.
- **Label** (500, 0.875rem): chips, field labels, meta lines. Never smaller than 0.75rem; staff screens prefer ≥ 0.875rem.

**The Tabular Rule.** Money, time, quantities and order numbers use tabular numerals so columns and live timers do not jitter.

**The Kyrgyz Length Rule.** Every label is laid out for the longer Kyrgyz string; a screen is not done until KG fits without clipping or a broken row.

## Layout

- 4 px grid. Groups 8 px apart, card padding 16–24 px, screen inset 16 px on phones, 24 px on wide screens.
- Guest pages: single column, max ~28rem content on phones, bottom area reachable by thumb; one primary action per screen.
- Working screens: header bar (bordeaux) with screen title and actions; content in columns that collapse by priority — what needs attention (alerts, new orders) comes first on narrow screens.
- Breakpoints: Tailwind defaults (sm 640, md 768, lg 1024, xl 1280). Tablet (1024) is a primary size for hall and kitchen; never hide urgent content below the fold there.
- The order board is laid out for 1920×1080 read from 5 m.

## Elevation & Depth

Flat and tonal. Depth comes from white cards on cream, status tints and the dark kitchen ground. Shadows are rare and soft (a single small ambient shadow on the guest table card); dialogs sit on a 50 % black scrim. No hard offset shadows, no glow.

**The Tablecloth Rule.** If a surface needs to stand out, change its tone (white on cream, tint on white) before reaching for a shadow.

## Shapes

- Controls (buttons, fields): gently rounded (12px).
- Cards, panels, dialogs: rounded (16px).
- Chips, the table badge, category pills: fully round.
- Ticket frame: thin 2px border in the current colour around the number, small radius (6px), echoing the FOOD CITY wordmark.

## Components

### Buttons
- **Primary:** bordeaux fill, cream text, 12px radius, ≥ 44 px tall (staff 48 px), semibold. Presses down to 97 % in 100 ms; hover deepens to #5e1229.
- **Secondary:** status-new tint with ink text. On a tinted surface use a white button instead, so it never melts into its background.
- **OK / Danger:** status inks as fills with white text — confirm money and completion, destructive actions.
- **Header buttons (staff):** cream outline on bordeaux; the highlighted state (cream fill, bordeaux text) means "needs you now" and nothing else.

### Fields
- White, 1px muted border at 50 %, 12px radius, ≥ 44 px. Focus: 2px bordeaux outline with 2px offset (cream outline on night; bordeaux again inside white dialogs on night).

### Cards and lists
- White card on cream, 16px radius, 16–24 px padding, no border unless it carries a state (selected: 4px bordeaux ring; problem: 2px status-cancel-ink border).

### Status chips
- Pill, status tint with its ink, label text; always contains the status word.

### Dialogs and sheets
- Bottom sheet on phones (slides up 320 ms, cubic-bezier(0.32, 0.72, 0, 1)), centred dialog from 640 px (pop-in 200 ms). Esc closes, focus is trapped and returned. Close button says «Закрыть».

### Staff header
- Bordeaux bar: «Food City · <screen>» left, actions, language switch, logout right; wraps on narrow screens without hiding actions.

### Kitchen ticket card
- Night card, cream text, order number large, timer «прошло / обещано» tabular, actions ≥ 48 px with the completing action first and filled.

### Hall plan tile
- Table number plus a short status word; background from the status palette; problem tiles in status-cancel-ink with white text; ≥ 44 px.

## Do's and Don'ts

### Do:
- **Do** keep one bordeaux primary action per screen region.
- **Do** write status in words on every chip, tile and row; colour only confirms it.
- **Do** set money, time and order numbers in tabular numerals.
- **Do** check every screen in Kyrgyz and Russian before calling it done.
- **Do** say plainly when the connection is lost and what to do instead.
- **Do** keep touch targets ≥ 44 px (≥ 48 px on kitchen and waiter screens).
- **Do** keep example dish photos in one look (off-white plate, dark walnut table, light from the left, 45°, 4:3) and caption them «Фото для примера» until real photos replace them.

### Don't:
- **Don't** use venue accents (KESE copper) as text on cream or white.
- **Don't** use Tailwind's default pastel palette for statuses; use the status tokens.
- **Don't** add gradients, glow, emoji icons, glass for decoration, or a coloured bar down one side of a card.
- **Don't** show editor scaffolding (dot grids, DEMO stamps) on working screens.
- **Don't** put two filled primary buttons side by side.
- **Don't** show a success state the server has not confirmed.
- **Don't** reintroduce promo codes or loyalty points in the UI.
