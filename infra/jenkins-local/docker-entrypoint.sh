#!/bin/sh
set -eu

mkdir -p /var/jenkins_home/init.groovy.d
for script in /usr/share/jenkins/ref/init.groovy.d/*.groovy; do
    install -o jenkins -g jenkins -m 0644 "$script" "/var/jenkins_home/init.groovy.d/$(basename "$script")"
done

if [ -S /var/run/docker.sock ]; then
    socket_gid="$(stat -c '%g' /var/run/docker.sock)"
    socket_group="$(getent group "$socket_gid" | cut -d: -f1 || true)"
    if [ -z "$socket_group" ]; then
        socket_group=docker-host
        groupadd -g "$socket_gid" "$socket_group"
    fi
    usermod -aG "$socket_group" jenkins
fi

exec gosu jenkins /usr/local/bin/jenkins.sh "$@"
