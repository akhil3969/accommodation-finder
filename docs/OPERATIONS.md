# Running the public site

Everything runs on one server from `deploy/docker-compose.yml`: Caddy (HTTPS), the website,
the API, MySQL and a daily backup. CI starts the same files on every pull request.

Try it on your own computer first. With `SITE_ADDRESS=localhost` it needs no domain, but the
browser warns about the certificate.

## Launch, once

1. **Server.** Any Linux server with Docker and 2 GB of memory or more. Open only ports 22,
   80 and 443. Copy this repository to it.
2. **Domain.** Add an `A` record for the domain that points at the server. Caddy then gets the
   certificate by itself and renews it.
3. **Settings.** `cp deploy/.env.example deploy/.env`, then `chmod 600 deploy/.env` and fill it
   in. Never reuse a secret from your computer or from staging.
4. **Email.** See below. Without it nobody can verify an address or reset a password.
5. **Images.** Each push to `main` that passes CI publishes images named after the commit. They
   are private at first, so log the server in once with a GitHub token that has only the
   `read:packages` permission: `docker login ghcr.io -u <your GitHub name>`.
6. **Go live.** `scripts/deploy.sh <full commit id>`.
7. Sign in as the admin, then remove `ADMIN_EMAIL` and `ADMIN_PASSWORD` from `deploy/.env`.
8. Try the things that only work for real: register, open the verification email, reset the
   password, upload a photo, and open the site on your phone.

## Staging

A second, small server with its own domain (such as `staging.example.com`), its own
`deploy/.env` and `SEO_INDEXABLE=false`. Deploy every version there first. Never copy real
user data to it.

## Deploy and roll back

```bash
scripts/deploy.sh <full commit id>   # back up, start, smoke test; puts the old version back on failure
scripts/deploy.sh --rollback         # back to the version before this one
```

A deploy interrupts the site for about 20 seconds.

A rollback changes the code and leaves the database as it is. So that this keeps working:

- A migration only adds tables or columns.
- Something that is no longer used is deleted in a later release, once no rollback needs it.

If a migration damaged data, restore the backup that `deploy.sh` made just before it.

## Backups

The `backup` container saves the database and the photos to `backups/` every day, and keeps them
for 30 days. It alerts the webhook when it fails.

**Copy them off the server.** A backup on the same disk is lost together with the database. For
example, daily with cron, to storage that only this server can write to:

```bash
0 4 * * * aws s3 sync /path/to/accommodation-finder/backups s3://your-bucket/ --only-show-errors
```

**Test them.** `scripts/verify-backup.sh` restores the newest one into a throwaway database, starts
the app on it and compares it with the live site. Run it monthly. It does not touch live data.

**Restore for real.** This replaces everything that is live now:

```bash
export VERSION="$(cat deploy/.state/current)" BACKUP=accommodation_finder-20260101T000000Z
compose="docker compose --project-directory deploy"
$compose stop backend
$compose exec backup bash /scripts/backup-db.sh /backups     # keep what is there now, too
$compose exec backup bash -c 'MYSQL_PWD=$DB_PASSWORD mysql -h mysql -u $DB_USER -e "DROP DATABASE accommodation_finder"'
$compose exec backup bash /scripts/restore-db.sh /backups/$BACKUP.sql.gz
docker run --rm -v accomfinder_listing-photos:/photos -v "$PWD/backups:/backups:ro" \
  mysql:8.0 tar -C /photos -xzf /backups/$BACKUP.photos.tar.gz
scripts/deploy.sh "$VERSION"
```

## Email that arrives

Choose a provider (Brevo, Postmark, Amazon SES), verify the domain there, and put its SMTP details
in `deploy/.env`. Then add three DNS records. The provider shows the exact values for the first two.

| Record | Name | Value |
|---|---|---|
| SPF | `example.com` TXT | `v=spf1 include:<your provider> -all` (only one SPF record per domain) |
| DKIM | name given by the provider | key given by the provider |
| DMARC | `_dmarc.example.com` TXT | `v=DMARC1; p=none; rua=mailto:you@example.com` |

Check with `dig +short TXT example.com` and `dig +short TXT _dmarc.example.com`. Then send a
verification email to a Gmail address, open "Show original" and look for three times PASS. After
two weeks without failures in the DMARC reports, change `p=none` to `p=quarantine`.

## Watching it

| What | How |
|---|---|
| Server errors, failed backups | Set `ALERT_WEBHOOK_URL` to a Slack or Discord webhook |
| Browser crashes | Same webhook, and in the log |
| Is it up? | Set the GitHub repository variable `SITE_URL`: the Uptime workflow runs the smoke test about every 15 minutes. Add a free one-minute monitor (UptimeRobot, Better Stack) on `/actuator/health` |
| Speed | `/actuator/prometheus` with `METRICS_TOKEN` (`http_server_requests`, `web_vitals`). Slow requests are logged as `SLOW` |
| Visits | Admin page, Overview tab |
| Logs | `docker compose --project-directory deploy logs -f backend`. Every answer carries an `X-Request-Id` that is also in the log |

The metrics are only reachable from inside the server, because the website container does not pass
`/actuator` on, apart from the health check.

## Costs

Set these on the day you open an account, before anything runs:

- A monthly budget with an alert at 50%, 80% and 100% (hosting and storage).
- A hard cap where one is offered, or a prepaid balance.
- The daily sending limit of the email provider.

The app calls no paid service. Address lookup, map tiles and neighbourhood data are free, and
visitors are limited to 300 API calls a minute each.

## If a secret leaks

1. Put a new value in `deploy/.env` and run `scripts/deploy.sh` with the current version. A new
   `JWT_SECRET` signs everybody out.
2. For the database password, first change it in MySQL: `ALTER USER 'accomfinder' IDENTIFIED BY '...'`.
3. Deleting it from git does not undo the leak. Always replace it.

The Security workflow scans all of the git history for secrets, and the dependencies for known
vulnerabilities. `osv-scanner.toml` lists the ones set aside, with the reason.

Spring Boot 3.5 no longer gets free security updates. Move to Spring Boot 4 before those
exceptions run out on 31 March 2027.
