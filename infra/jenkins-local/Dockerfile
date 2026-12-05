ARG JENKINS_BASE_IMAGE=jenkins/jenkins:jdk21
FROM ${JENKINS_BASE_IMAGE}

USER root

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl git gnupg openssh-client gosu unzip \
    && mkdir -p /etc/apt/keyrings \
    && curl -fsSL https://download.docker.com/linux/debian/gpg | gpg --dearmor -o /etc/apt/keyrings/docker.gpg \
    && chmod a+r /etc/apt/keyrings/docker.gpg \
    && . /etc/os-release \
    && echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/debian ${VERSION_CODENAME} stable" > /etc/apt/sources.list.d/docker.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends docker-ce-cli docker-buildx-plugin \
    && apt-get purge -y --auto-remove gnupg \
    && rm -rf /root/.cache /tmp/* /var/lib/apt/lists/*

ARG KUBECTL_VERSION=v1.31.4
RUN arch="$(uname -m)" \
    && curl -fsSL "https://awscli.amazonaws.com/awscli-exe-linux-${arch}.zip" -o /tmp/awscliv2.zip \
    && unzip -q /tmp/awscliv2.zip -d /tmp \
    && /tmp/aws/install \
    && curl -fsSL "https://dl.k8s.io/release/${KUBECTL_VERSION}/bin/linux/$(dpkg --print-architecture)/kubectl" -o /usr/local/bin/kubectl \
    && chmod 755 /usr/local/bin/kubectl \
    && rm -rf /tmp/aws /tmp/awscliv2.zip

RUN mkdir -p /var/jenkins_home/.gradle \
    && chown -R jenkins:jenkins /var/jenkins_home/.gradle

COPY plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli --plugin-file /usr/share/jenkins/ref/plugins.txt

COPY init.groovy.d/ /usr/share/jenkins/ref/init.groovy.d/
COPY docker-entrypoint.sh /usr/local/bin/health-mr-jenkins-entrypoint

RUN chmod 755 /usr/local/bin/health-mr-jenkins-entrypoint

ENTRYPOINT ["/usr/local/bin/health-mr-jenkins-entrypoint"]
