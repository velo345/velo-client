#!/bin/bash
# Moves the whole live Velo host (API server, bot, panel, library, YouTrack, Caddy + certificates, websites, spirit-bot)
# from one machine to another with about a minute of downtime and no split data:
#   1. stop everything that writes on the old host (services + YouTrack container)
#   2. final rsync old -> new (the new host pulls over SSH with agent forwarding)
#   3. start everything on the new host, health checks through --resolve
#   4. the old host forwards: nginx sends every Velo host (incl. YouTrack) over HTTPS to the new one, and nft DNAT
#      forwards the relay port 25600 (World Hosting TCP + voice UDP). Players whose DNS still says "old" land on the
#      new host anyway. Then point DNS at the new host.
# The new host must be prepared first (packages, users, configs, docker network "proxy" 172.18.0.0/16, an initial
# rsync) - see velo_server_infra memory / the 2026-12-05 move.
# Rollback: on the new host stop the services; on the old host: /root/velo.conf.pre-move back to
# /etc/nginx/conf.d/velo.conf, /root/Caddyfile.pre-move back, restart nginx + caddy reload, `nft delete table ip
# velo_move`, enable + start the services and `sh /opt/velo/run-youtrack.sh`.
#
#   tools/server/cutover.sh <old-ssh> <new-ssh> <old-ip> <new-ip>
# Needs the deploy key in ssh-agent (ssh-add ~/.ssh/velo_deploy).
set -euo pipefail
OLD=$1 NEW=$2 OLD_IP=$3 NEW_IP=$4
HERE=$(cd "$(dirname "$0")" && pwd)
SERVICES="velo-server velo-bot velo-panel velo-library spirit-bot"

echo "== 1. stopping on $OLD"
ssh "$OLD" "systemctl stop velo-backup.timer; systemctl stop $SERVICES; docker stop -t 60 youtrack >/dev/null; echo stopped"
ssh "$NEW" "systemctl stop $SERVICES 2>/dev/null; docker rm -f youtrack >/dev/null 2>&1; true"

echo "== 2. final sync $OLD -> $NEW"
ssh -A "$NEW" "set -e
O=root@$OLD_IP
for p in /opt/velo/ /opt/spirit-bot/ /opt/youtrack/ /var/www/ /var/lib/velo-panel/ /etc/velo/ /etc/velo-panel/ /home/pwjzns/; do
	mkdir -p \$p; rsync -aH --delete \$O:\$p \$p
done
du -sh /opt/velo/server/data /opt/youtrack/data"

echo "== 3. starting on $NEW"
scp -q "$HERE/nginx/velo.conf" "$NEW:/etc/nginx/conf.d/velo.conf"
ssh "$NEW" "set -e
systemctl daemon-reload
nginx -t 2>&1 | tail -1; systemctl restart nginx
systemctl enable --now velo-firewall >/dev/null 2>&1 || systemctl restart velo-firewall
cd /home/pwjzns/proxy && docker compose up -d >/dev/null 2>&1 && docker exec caddy caddy reload --config /etc/caddy/Caddyfile >/dev/null 2>&1 || true
sh /opt/velo/run-youtrack.sh
systemctl enable --now $SERVICES velo-backup.timer >/dev/null 2>&1
sleep 8; systemctl is-active $SERVICES | tr '\n' ' '; echo"
for h in api.velo-client.com/v1/health velo-client.com/ panel.velo-client.com/ youtrack.velo-client.com/; do
	curl -s -o /dev/null -w "new host $h %{http_code}\n" --resolve "${h%%/*}:443:$NEW_IP" "https://$h" || true
done

echo "== 4. $OLD forwards to $NEW"
scp -q "$HERE/nginx/velo-forward.conf" "$OLD:/root/velo-forward.conf"
ssh "$OLD" "set -e
cp /etc/nginx/conf.d/velo.conf /root/velo.conf.pre-move
cp /root/velo-forward.conf /etc/nginx/conf.d/velo.conf
nginx -t 2>&1 | tail -1
systemctl restart nginx
sleep 1
tail -n 3 /var/log/nginx/error.log | grep -i emerg && exit 1 || true
# YouTrack went straight to the container; now through the forwarding nginx like every other host.
cp /home/pwjzns/proxy/Caddyfile /root/Caddyfile.pre-move
sed -i 's|reverse_proxy youtrack:8080|reverse_proxy 172.18.0.1:8080|' /home/pwjzns/proxy/Caddyfile
# sed -i swaps the inode: a single-file bind mount keeps the old file, so reload is not enough - restart
docker restart caddy >/dev/null
systemctl disable $SERVICES velo-backup.timer >/dev/null 2>&1 || true
docker update --restart=no youtrack >/dev/null
# Relay port (World Hosting TCP + voice UDP) -> new host, kernel NAT (no user-space copy).
nft -f - <<EOF
table ip velo_move
delete table ip velo_move
table ip velo_move {
	chain pre { type nat hook prerouting priority dstnat; tcp dport 25600 dnat to $NEW_IP; udp dport 25600 dnat to $NEW_IP; }
	chain post { type nat hook postrouting priority srcnat; ip daddr $NEW_IP tcp dport 25600 masquerade; ip daddr $NEW_IP udp dport 25600 masquerade; }
}
EOF
iptables -C DOCKER-USER -d $NEW_IP -p tcp --dport 25600 -j ACCEPT 2>/dev/null || iptables -I DOCKER-USER -d $NEW_IP -p tcp --dport 25600 -j ACCEPT
iptables -C DOCKER-USER -d $NEW_IP -p udp --dport 25600 -j ACCEPT 2>/dev/null || iptables -I DOCKER-USER -d $NEW_IP -p udp --dport 25600 -j ACCEPT
iptables -C DOCKER-USER -s $NEW_IP -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT 2>/dev/null || iptables -I DOCKER-USER -s $NEW_IP -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
echo forwarding on"
for h in api.velo-client.com/v1/health velo-client.com/ youtrack.velo-client.com/; do
	curl -s -o /dev/null -w "via old host $h %{http_code}\n" --resolve "${h%%/*}:443:$OLD_IP" "https://$h" || true
done
timeout 5 bash -c "</dev/tcp/$OLD_IP/25600" && echo "relay via old host: open" || echo "relay via old host: CLOSED"
