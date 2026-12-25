#!/usr/bin/env bash
# A throwaway certificate authority and server certificate for the fake internet.  certs.sh <dir> <java home>
set -eu
dir=$1; java=$2
mkdir -p "$dir"; cd "$dir"
[ -f truststore.p12 ] && grep -q '::1' hosts && exit 0
rm -f truststore.p12
hosts="localhost api.velo-client.com login.microsoftonline.com user.auth.xboxlive.com xsts.auth.xboxlive.com api.minecraftservices.com sessionserver.mojang.com textures.minecraft.net cdn.modrinth.com api.modrinth.com velo.test other.velo.test market.phantom-node.com"
san=$(for h in $hosts; do printf 'DNS:%s,' "$h"; done); san=${san%,}
openssl req -x509 -newkey rsa:2048 -nodes -days 30 -subj '/CN=gate CA' -keyout ca.key -out ca.pem \
	-addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign' 2>/dev/null
openssl req -newkey rsa:2048 -nodes -subj '/CN=gate' -keyout server.key -out server.csr 2>/dev/null
printf 'subjectAltName=%s\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n' "$san" > ext
openssl x509 -req -in server.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 30 -extfile ext -out server.pem 2>/dev/null
"$java/bin/keytool" -importcert -noprompt -alias gate -file ca.pem -keystore truststore.p12 -storetype PKCS12 -storepass gatepass >/dev/null 2>&1
printf '::1 velo.test\n127.0.0.1 %s\n' "$hosts" > hosts
echo 'nameserver 127.0.0.1' > resolv.conf
