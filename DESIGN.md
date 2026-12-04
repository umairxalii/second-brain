# Second Brain: DESIGN.md

The look and feel of the app, written for AI agents and anyone adding screens. It's based on Apple: a soft grey page, white rounded cards, one blue accent, pill-shaped buttons and round ticks. Every value lives as a CSS variable in the **"Apple layer"** at the end of the `<style>` block in `index.html`. Use the variables and never hard-code colours.

## Colours

| Role | Variable | Light | Dark |
|---|---|---|---|
| Page | `--bg` | #f5f5f7 | #000000 |
| Sidebar | `--side` | #ececf0 | #1c1c1e |
| Cards, pop-ups | `--card` | #ffffff | #1c1c1e |
| Text / titles | `--text` / `--ink` | #1d1d1f | #f5f5f7 |
| Secondary text | `--muted` | #6e6e73 | #a1a1a6 |
| Hints, placeholders | `--faint` | #86868b | #86868b |
| Hairline | `--line` | #e5e5ea | #2c2c2e |
| Stronger border | `--line-2` | #d2d2d7 | #3a3a3c |
| Soft grey surface | `--secondary` | #e8e8ed | #2c2c2e |
| Hover / selected row | `--hover` / `--active` | rgba(0,0,0,.04 / .07) | rgba(255,255,255,.06 / .10) |
| Accent (Apple blue) | `--accent` | #0071e3 | #0a84ff |
| Accent tint (chosen chip, focus ring, selection) | `--sel` | rgba(0,113,227,.12) | rgba(10,132,255,.25) |
| Danger / success | `--red` / `--green` | #e30000 / #248a3d | #ff453a / #30d158 |

Tags use a soft label palette: `--c-<colour>` is the background and `--t-<colour>` is the text, for gray, blue, green, orange, red, purple and yellow.

## Type
- System font (SF Pro on Apple devices, falling back to **Inter** elsewhere) via `--font-sans`. Use Geist Mono (`--mono`) only for times, keys and code.
- Page title: 40px, weight 700, letter-spacing -0.025em. Body: 14px, weight 400. Sidebar: 14px, weight 500. Section labels: 12px, weight 500, sentence case (never uppercase).

## Shape and depth
- Corners: `--r-xs` 5px (tags), `--r-sm` 8px (small buttons), `--r` 10px (inputs), `--r-lg` 14px (pop-ups, toasts), `--r-xl` 18px (cards). Buttons, filter chips and the floating button are pills.
- In light mode, cards are white on the grey page with no border. In dark mode they get a `--line` hairline. On hover a card gets `--lift`. Pop-ups, the drawer and toasts use `--shadow`.

## Components
- **Primary button**: blue pill, white text. Use only one per area.
- **Other buttons**: white pill with a `--line-2` border. **Ghost** buttons have no border.
- **Filter chips**: outline pill. When chosen: `--sel` fill with blue text.
- **Sidebar**: grey. The selected row gets an `--active` tint and bolder text.
- **Tabs**: grey text, and the chosen tab is dark with a dark underline.
- **Checkbox**: round; blue when done.
- **Inputs**: hairline border; blue border plus a `--sel` ring on focus.
- **Page header**: a large plain line icon (no box), then the title, then a muted one-line description.

## Do / Don't
- Do keep blue for primary actions, links, focus and "chosen" states only.
- Do use company colours only for the small dots and bars that identify a company.
- Don't add heavy shadows, gradients or a second accent colour.
- Don't uppercase labels or bold body text.
- The tailored CV (`.cvdoc`) has its own print layout and is **not** part of this theme.
