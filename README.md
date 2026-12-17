# Eat.na: Namibian food marketplace

A web marketplace where Windhoek home cooks, food stalls, bakeries and restaurants sell food, and customers order it for pickup or delivery. Built from the *Namibian Food Marketplace SRS v1.0*, plus five changes that came out of the scenario review:

1. **Prep time and pickup slots.** Every food item has a prep time, and customers pick a pickup time at checkout.
2. **Today's portions.** Sellers set how many portions they have today. The count resets every morning, and the item shows "Sold out" automatically when it runs out.
3. **Accept countdown.** Sellers have a set number of minutes to accept an order (10 by default). Both sides see the countdown. When it runs out, or the seller rejects the order, the order closes and the customer is shown similar sellers nearby.
4. **Landmark delivery.** Delivery addresses are suburb + landmark + phone, and each seller sets a flat fee per suburb.
5. **Cash and eWallet/EFT payments.** The seller confirms the money arrived, and payment status is tracked separately from order status.

## Where I left off (28 Oct 2026)

**Done, but not committed yet**
- Home page redesign: full-screen hero photo with a dark fade on the text side, orange band behind the cards, darker green, category photo tiles that wrap instead of scrolling, and real food photos from Unsplash.
- Monthly 8% commission: statements, seller and admin Fees pages, fees hold, and auto-complete 48 h after handover. See [How Eat.na earns](#how-eatna-earns-monthly-commission).
- All 22 tests pass.

**To do before going live**
- [x] Real bank/eWallet details are set on this PC in the environment variable `EATNA_COMMISSION_PAYMENTINSTRUCTIONS`, so they stay out of git. **Set the same variable on the live server.**
- [x] Sharper hero photo: `static/img/hero-vendor.jpg` is now 1920px wide, from [Sweet Life on Unsplash](https://unsplash.com/photos/a-woman-preparing-food-in-a-kitchen-ChnlTSkmw9Y), free under the Unsplash License. It replaces a 612px stock preview that wasn't licensed. On wide screens the photo fills the right part of the hero.
- [x] Stock photos: keeping the category photos for dishes without their own photo (`config/Photos.java`).
- [ ] Commit the work. Suggested split: one commit for the redesign, one for commission.

**Housekeeping**
- [x] `JAVA_HOME` is set to JDK 25 (`C:\Users\HP\.jdk\temurin-25`) for your user. Open a new terminal for it to take effect.
- [x] Deleted `./data`, so the demo data with the new food photos loads on the next start.
- [ ] Delete the stray `C:\c` folder by hand. It holds an empty test database that was created by mistake and is safe to remove.

**Ideas for next time**
- WhatsApp alerts (planned for later). Nothing is sent yet, so leave `eatna.notifications.whatsapp-enabled=false`: turning it on only marks messages `SENT` without sending them. Steps: a Meta Business account, approved message templates, an opt-in at sign-up, then the provider call in `NotificationService`. A free first step is "Chat on WhatsApp" (`wa.me`) buttons.
- Paid "Featured" spots for sellers on the home page.
- Bring the new look to the seller pages, e.g. cover photos on seller profiles.
- Later: an online payment provider (PayToday, DPO Pay, Paygate) that splits each payment, so commission is collected automatically. Check the Bank of Namibia rules first.

## Put it online

See [DEPLOY.md](DEPLOY.md): Railway with MySQL, built from the `Dockerfile`, with secrets in environment variables.

## Run it

You need **Java 25 (LTS)**. Nothing else: by default the app uses an embedded H2 database stored in `./data`.

```bash
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run
```

Then open http://localhost:8080. The first start loads demo sellers and menus for Windhoek.

| Role | Login | Password |
|---|---|---|
| Customer | `demo@eat.na` | `demo12345` |
| Seller | `meme@eat.na` (also `kapana@`, `bakery@`, `lunch@`, `fish@`) | `seller1234` |
| Admin | `admin@eat.na` | `admin1234` |

`fish@eat.na` (Swakop Fish Shack) starts out unverified, so you can try the admin verification flow.

To start from an empty database, stop the app and delete the `data/` folder. To turn off demo data, set `eatna.seed-demo-data=false`.

### Using MySQL

```sql
CREATE DATABASE eatna CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

```bash
DB_USER=root DB_PASSWORD=secret ./mvnw spring-boot:run -Dspring-boot.run.profiles=mysql
```

The `DB_HOST`, `DB_PORT` and `DB_NAME` settings are also available (see `application-mysql.properties`). Tables are created automatically.

### Tests

```bash
./mvnw test
```

The tests cover the order state machine, the full order loop through to the review, portion overselling, expiry, the eWallet confirm-and-refund flow, delivery suburbs, isolation between sellers, and role-based access.

## What's in it

**Customers** (browsing needs no account)
- A home page, search with filters (category, suburb, seller type, pickup/delivery, max price, available now), food pages and seller pages with shareable URLs (`/s/<seller>`).
- A cart that holds one seller's food, then checkout: pickup time or delivery by suburb + landmark, and payment by cash, eWallet or EFT.
- An order page showing the live status, the accept countdown, payment instructions and an "I've sent the money" button, the order history, and alternative sellers if the order fails.
- Confirming that the food arrived, a review once the order is completed, and in-app notifications.

**Sellers**
- Sign up, after which an admin has to verify them before they go public. They can build their menu while they wait.
- A dashboard with new orders, their countdowns and one-tap Accept. It refreshes itself.
- On each order: accept, reject (with a reason), prepare, ready, collected or out for delivery, delivered, complete, cancel (with a reason), confirm payment and mark refunds.
- A menu with photos, prep time, daily portions, allergens and tags, plus quick controls for sold out, available or hidden.
- Profile, pickup directions, payment instructions, delivery suburbs and fees, the accept time limit, and pausing the storefront.
- Reviews and reports: orders, sales, most ordered, and rejected/expired/cancelled counts.
- A Fees page: this month's commission so far, monthly statements with the orders behind each one, and how to pay.
- Verification at sign-up: an ID or passport and 1–3 kitchen or stall photos are required, and a health certificate is optional. The Verification page shows the review status, lets sellers fix documents after a rejection and ask again, and lets them add a health certificate later.

**Admins**
- A dashboard, and seller verification. Each seller has a review page with their documents and a checklist: ID matches the name, phone confirmed by a call, kitchen looks clean. A shop can't be verified until its documents are in and every check is ticked. Admins also reject with a reason, suspend, reinstate, and confirm health certificates. Verification documents are stored outside `/uploads` (`eatna.private-dir`) and only admins and the seller who uploaded them can open them.
- Orders, resolving delivery problems, review moderation, categories, users, the audit log and the notification log.
- Fees: every seller's statements, totals outstanding, overdue and collected, marking statements paid or waived, and putting a shop on hold for overdue fees.

## How Eat.na earns: monthly commission

Listing is free. Sellers pay **8%** of the food they sell, billed once a month.

- **What is charged:** the food subtotal of orders **completed** in that calendar month (Windhoek time). Delivery fees, and rejected, expired or cancelled orders, are never charged.
- **Statements** are issued automatically for the previous month: daily at 06:00 and on every startup, so a server that was down on the 1st still catches up. Re-running never bills twice. Months with no completed orders get no statement. Each statement keeps the rate it was issued at.
- **Paying:** sellers pay outside the app using the statement reference (e.g. `FEE-12-202610`), and an admin marks it paid under Admin › Fees.
- **Overdue:** after 14 days the seller gets one reminder. An admin can then **put the shop on hold**: it's hidden from customers and can't take orders, but the seller can still log in and see what they owe. The hold lifts by itself once nothing is overdue.
- **Orders can't be left open to dodge fees:** collected or delivered orders complete automatically 48 hours after handover.

Settings in `application.properties`:

| Property | Default | Meaning |
| --- | --- | --- |
| `eatna.commission.rate` | `0.08` | Share of the food subtotal |
| `eatna.commission.grace-days` | `14` | Days to pay before a statement is overdue |
| `eatna.commission.payment-instructions` | placeholder | Shown to sellers on their Fees page. Keep the real account details out of git: set them in the environment variable `EATNA_COMMISSION_PAYMENTINSTRUCTIONS`, which overrides this. |

## How it's built

- **Spring Boot 4.1** (Spring MVC, Spring Security, Spring Data JPA), with **Thymeleaf** pages rendered on the server and a small amount of JavaScript. The pages are mobile-first and light enough for slow connections.
- **Business rules live in the services**, never in pages (SRS 9.1):
  - `OrderService`: the only place an order's status changes. It checks the allowed transitions in `OrderStatus`, records an order event and an audit entry, reserves and releases portions, and keeps the payment status in step.
  - `CartService`: one seller per cart, rechecking prices and availability.
  - `OrderExpiryJob`: expires unanswered orders every 30 seconds, and completes orders left open 48 hours after handover.
  - `CommissionService` and `CommissionJob`: monthly commission statements, reminders and fee holds.
- **Order placement** locks the food rows, so two customers can't both buy the last portion.
- **Item names and prices are copied into each order**, so menu edits never change past orders.
- **WhatsApp/SMS alerts** go through `NotificationService`. Until a provider is connected they are recorded as `LOGGED` (see Admin, Audit & notifications). Set `eatna.notifications.whatsapp-enabled=true` and add the provider call there.
- **Food photos** are saved to `./uploads`. Move them to object storage before going to production.

```
src/main/java/na/eat/marketplace
├── config/   security, time zone (Africa/Windhoek), formatting, demo data
├── domain/   entities and enums (OrderStatus holds the state machine)
├── repo/     Spring Data repositories
├── service/  business rules
└── web/      controllers: shop, cart/checkout, customer orders, seller/, admin/
```

## Still open (SRS section 15)

- **Online card payments.** No gateway yet. The `Payment` record already has a reference field and is kept separate from the order status.
- **Real WhatsApp/SMS sending, and phone OTP at sign-up.**
- **Featured listings** (paid placement on the home page).
- **Collecting commission automatically** through an online payment provider that splits the payment, instead of sellers paying statements by hand.
- **Delivery partners (P3).** The order record doesn't need to change for these.
- **Before a production launch:** database migrations (Flyway), and photo storage outside the server.
