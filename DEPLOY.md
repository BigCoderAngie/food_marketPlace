# Putting Eat.na online (Railway)

Railway builds the app from the `Dockerfile` every time you push to `main` on GitHub. The site uses three Railway pieces:

- the **app**, built from this repo
- a **MySQL** database
- a **volume** at `/data` for photos that sellers upload

The live site runs with the `prod` profile ([application-prod.properties](src/main/resources/application-prod.properties)). It loads no demo data. On the first start it creates the 8 food categories and your admin account.

## 1. Create the project

1. Sign in at [railway.com](https://railway.com) with your GitHub account and add a payment method.
2. Choose **New Project**, then **Deploy from GitHub repo**, and pick `food_marketPlace`. Railway finds the `Dockerfile` and starts a build. The first deploy fails until steps 2 and 3 are done.
3. In the same project choose **+ Create**, then **Database**, then **MySQL**.

## 2. Set the app's variables

Open the app service, go to **Variables**, then **Raw Editor**, and paste the text below. Replace the values marked `<...>`.

```
MYSQLHOST=${{MySQL.MYSQLHOST}}
MYSQLPORT=${{MySQL.MYSQLPORT}}
MYSQLDATABASE=${{MySQL.MYSQLDATABASE}}
MYSQLUSER=${{MySQL.MYSQLUSER}}
MYSQLPASSWORD=${{MySQL.MYSQLPASSWORD}}
EATNA_ADMIN_EMAIL=<your email>
EATNA_ADMIN_PASSWORD=<a strong password, at least 10 characters>
EATNA_COMMISSION_PAYMENTINSTRUCTIONS=<your bank and eWallet details, as on your PC>
EATNA_BASE_URL=https://<your Railway address from step 4, or your domain later>
EATNA_SUPPORTCONTACT=<how people reach you, e.g. WhatsApp 081 000 0000>
```

`EATNA_SUPPORTCONTACT` appears on the login page and in the footer. People who forget their password contact you there. An admin then resets it under **Admin › Users**.

The `${{MySQL...}}` lines link the app to the database. Railway fills them in for you, so leave them exactly as they are.

## 3. Add the volume for uploaded photos

Right-click the app service and choose **Attach volume**. Set the mount path to `/data`. Without the volume, photos that sellers upload disappear on every deploy.

## 4. Get an address and test

1. Open the app service, then **Settings**, then **Networking**, and choose **Generate Domain**. You get an address like `something.up.railway.app`.
2. Open that address, log in with `EATNA_ADMIN_EMAIL` and `EATNA_ADMIN_PASSWORD`, and check the admin pages.
3. The admin account is created only once. After you've logged in, you can delete `EATNA_ADMIN_PASSWORD` from Variables.

## 5. Connect your domain (optional, later)

The Railway address works fine for testing. Once you have the address from step 4, set `EATNA_BASE_URL` to it. If you buy a domain later:

1. Open the app service, then **Settings**, then **Networking**, choose **Custom Domain**, and type your domain (for example `www.yourdomain.na`).
2. Railway shows the DNS record to add: a **CNAME**, and sometimes a TXT record for verification. Add them wherever you manage the domain's DNS.
3. A root domain without `www` (for example `yourdomain.na`) needs a DNS provider that supports CNAME at the root, such as Cloudflare. If yours doesn't, use `www` and forward the root domain to it.
4. When Railway shows the domain as active, HTTPS works automatically. Set `EATNA_BASE_URL` to the new address.

## Day to day

- **Updating the site:** push to `main`. Railway rebuilds and redeploys within a few minutes. GitHub runs the tests separately (CI).
- **Logs:** open the app service, then **Deployments**, then **View logs**.
- **Backups:** turn on backups for the MySQL service in Railway, or export the database regularly. Customer orders and seller accounts live there.
- **Before many real users arrive:** the database tables are updated automatically on start (`ddl-auto=update`). Moving to Flyway migrations is on the to-do list in the README.
