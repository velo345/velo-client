#!/usr/bin/env bash
# Deploys the Velo server (jar), its nginx config, the host firewall, the share page script and the staff panel app
# (staff-site/) to the production box,
# keeping a backup of what was there. Safe to run again. Clients are NOT released by this.
#
#   tools/server/deploy-server.sh            -> velo-brand (the ssh alias in ~/.ssh/config; production since 2026-11-07)
#   tools/server/deploy-server.sh user@host
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
TARGET="${1:-velo-brand}"

./gradlew :server:shadowJar -q
# dev.velo-client.com (Velo Bridge docs + plugin jar): module list, config.yml and the jar are built first.
tools/devsite/build.sh
ssh "$TARGET" 'install -d -m 2775 -g velo /var/www/dev.velo-client.com'
rsync -rlptz --delete --chmod=D2775,F664 dev-site/ "$TARGET:/var/www/dev.velo-client.com/"
# The staff panel's static app (staff.velo-client.com) - before nginx, whose config serves it.
ssh "$TARGET" 'install -d -m 2775 -g velo /var/www/staff.velo-client.com'
rsync -rlptz --delete --chmod=D2775,F664 --exclude staff.part.js staff-site/ "$TARGET:/var/www/staff.velo-client.com/"
scp -q server/build/libs/velo-server.jar tools/server/nginx/velo.conf tools/server/host/firewall.nft velo-site/assets/clip.js \
	tools/server/nginx/snippets/velo-library.conf tools/server/nginx/snippets/velo-library-proxy.conf "$TARGET:/tmp/"
ssh "$TARGET" 'bash -s' <<'REMOTE'
set -euo pipefail
stamp=$(date +%F-%H%M%S)
mkdir -p /opt/velo/backups
cp /opt/velo/server/velo-server.jar "/opt/velo/backups/velo-server.jar.$stamp"
cp /etc/nginx/conf.d/velo.conf "/opt/velo/backups/velo.conf.$stamp"
cp /etc/velo/firewall.nft "/opt/velo/backups/firewall.nft.$stamp" 2>/dev/null || true
# keep only the 5 newest copies of each file kind (every deploy adds a ~280 MB jar - they filled the disk in 2026-11)
for kind in velo-server.jar velo-library.jar velo-panel.jar velo-bot.jar velo.conf velo-library.conf velo-library-proxy.conf firewall.nft; do
	{ ls -1t /opt/velo/backups/"$kind".* 2>/dev/null || true; } | tail -n +6 | xargs -r rm -f --
done

install -m 640 -o root -g velo /tmp/velo-server.jar /opt/velo/server/velo-server.jar
install -m 644 /tmp/velo.conf /etc/nginx/conf.d/velo.conf
# the Library's snippets (velo.conf includes them; see deploy-library.sh)
install -d -m 700 -o www-data -g root /var/cache/nginx/velo-library
install -m 644 /tmp/velo-library.conf /tmp/velo-library-proxy.conf /etc/nginx/snippets/
if nginx -t 2>/dev/null; then
	systemctl reload nginx
else
	echo "nginx config invalid - putting the old one back"
	cp "/opt/velo/backups/velo.conf.$stamp" /etc/nginx/conf.d/velo.conf
	nginx -t && systemctl reload nginx
fi
# World Hosting relay port (25600/tcp) - only our own table is replaced, never Docker's rules.
install -m 600 /tmp/firewall.nft /etc/velo/firewall.nft
systemctl restart velo-firewall
install -d /var/www/velo-client.com/assets
install -m 664 /tmp/clip.js /var/www/velo-client.com/assets/clip.js
chgrp velo /var/www/velo-client.com/assets/clip.js 2>/dev/null || true

systemctl restart velo-server
for i in $(seq 1 20); do
	curl -fsS http://127.0.0.1:8787/v1/health >/dev/null 2>&1 && break
	sleep 1
done
echo "health:   $(curl -fsS http://127.0.0.1:8787/v1/health)"
echo "partners: $(curl -fsS http://127.0.0.1:8787/v1/partners)"
echo "worlds:   $(curl -fsS http://127.0.0.1:8787/v1/worlds/public)"
ss -ltn | grep -q ':25600 ' && echo "relay:    listening on 25600" || echo "relay:    NOT listening"
ss -lun | grep -q ':25600 ' && echo "voice:    listening on 25600/udp" || echo "voice:    NOT listening"
tail -n 5 /var/log/nginx/error.log 2>/dev/null || true
rm -f /tmp/velo-server.jar /tmp/velo.conf /tmp/firewall.nft /tmp/clip.js /tmp/velo-library.conf /tmp/velo-library-proxy.conf
REMOTE
echo "Deployed. Backups are in /opt/velo/backups on $TARGET."
