pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
    }

    parameters {
        choice(name: 'DEPLOY_TARGET', choices: ['local', 'eks'], description: 'local = Docker Desktop Kubernetes, eks = AWS EKS')
        choice(name: 'DEPLOY_MODE', choices: ['push', 'gitops'], description: 'push = Jenkins가 kubectl로 배포, gitops = 이미지 태그만 Git에 커밋하고 ArgoCD가 배포 (eks 전용)')
        string(name: 'MODULES', defaultValue: 'emr-clinical,emr-finance,emr-support,emr-fhir', description: '배포할 모듈 (쉼표로 구분). 통합 앱은 emr-app 하나만 적습니다')
        string(name: 'AWS_REGION', defaultValue: 'ap-northeast-2', description: 'AWS 리전')
        string(name: 'ECR_REGISTRY', defaultValue: '', description: '<AWS_ACCOUNT_ID>.dkr.ecr.<AWS_REGION>.amazonaws.com')
        string(name: 'EKS_CLUSTER', defaultValue: 'health-mr', description: 'EKS 클러스터 이름')
        booleanParam(name: 'RUN_TESTS', defaultValue: true, description: '이미지 만들기 전에 테스트 실행')
        booleanParam(name: 'APPLY_CONFIG_SECRET', defaultValue: true, description: 'Jenkins Credentials의 설정 파일로 모듈별 Kubernetes Secret 갱신 (External Secrets를 쓰면 끕니다)')
        booleanParam(name: 'SEND_TELEGRAM', defaultValue: true, description: '완료·실패 시 Telegram 알림')
    }

    environment {
        NAMESPACE = 'health-mr'
        KUBECONFIG = "${WORKSPACE}/.kube/config"
    }

    stages {
        stage('준비') {
            steps {
                checkout scm
                script {
                    if (params.DEPLOY_TARGET == 'eks' && !params.ECR_REGISTRY?.trim()) {
                        error('DEPLOY_TARGET=eks 이면 ECR_REGISTRY가 필요합니다.')
                    }
                    if (params.DEPLOY_MODE == 'gitops' && params.DEPLOY_TARGET != 'eks') {
                        error('gitops 모드는 eks 대상에서만 씁니다.')
                    }
                    def shortSha = sh(script: 'git rev-parse --short=8 HEAD', returnStdout: true).trim()
                    env.IMAGE_TAG = "${shortSha}-${env.BUILD_NUMBER}"
                    env.IMAGE_PREFIX = params.DEPLOY_TARGET == 'eks' ? "${params.ECR_REGISTRY.trim()}/" : ''
                    def modules = params.MODULES.split(',').collect { it.trim() }.findAll { it }
                    if (modules.contains('emr-app') && modules.size() > 1) {
                        error('emr-app에는 네 모듈이 모두 들어 있어 함께 배포하면 예약 작업이 두 번 돕니다. emr-app만 적거나 emr-app을 빼 주세요.')
                    }
                    def overlay = (modules == ['emr-app'] ? 'app-' : '') + (params.DEPLOY_TARGET == 'eks' ? 'eks' : 'local')
                    env.OVERLAY = "infra/deploy/k8s/overlays/${overlay}"
                    env.MODULE_LIST = modules.join(' ')
                    echo "이미지 태그: ${env.IMAGE_TAG}, 모듈: ${env.MODULE_LIST}"
                }
            }
        }

        stage('테스트와 JAR 빌드') {
            steps {
                dir('java_backend') {
                    sh 'chmod +x gradlew'
                    script {
                        def tasks = env.MODULE_LIST.split(' ').collect { ":${it}:bootJar" }.join(' ')
                        sh "./gradlew ${params.RUN_TESTS ? 'test' : ''} ${tasks} --no-daemon --console=plain"
                    }
                }
            }
        }

        stage('이미지 빌드') {
            steps {
                script {
                    env.MODULE_LIST.split(' ').each { module ->
                        def jar = sh(
                            script: "ls java_backend/${module}/build/libs/*.jar | grep -v -- '-plain.jar' | head -1",
                            returnStdout: true
                        ).trim()
                        if (!jar) {
                            error("${module} bootJar 산출물을 찾지 못했습니다.")
                        }
                        def relative = jar.replaceFirst('^java_backend/', '')
                        sh "docker build -f java_backend/Dockerfile --build-arg JAR_FILE='${relative}' -t '${env.IMAGE_PREFIX}health-mr-${module}:${env.IMAGE_TAG}' java_backend"
                    }
                }
            }
        }

        stage('ECR 푸시') {
            when { expression { params.DEPLOY_TARGET == 'eks' } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'aws-health-mr-deployer', usernameVariable: 'AWS_ACCESS_KEY_ID', passwordVariable: 'AWS_SECRET_ACCESS_KEY')]) {
                    sh '''
                        set +x
                        aws ecr get-login-password --region "$AWS_REGION" \
                          | docker login --username AWS --password-stdin "$ECR_REGISTRY"
                        for module in $MODULE_LIST; do
                          docker push "${IMAGE_PREFIX}health-mr-${module}:${IMAGE_TAG}"
                        done
                    '''
                }
            }
        }

        stage('클러스터 연결') {
            when { expression { params.DEPLOY_MODE == 'push' } }
            steps {
                sh 'mkdir -p "$WORKSPACE/.kube"'
                script {
                    if (params.DEPLOY_TARGET == 'eks') {
                        withCredentials([usernamePassword(credentialsId: 'aws-health-mr-deployer', usernameVariable: 'AWS_ACCESS_KEY_ID', passwordVariable: 'AWS_SECRET_ACCESS_KEY')]) {
                            sh 'set +x; aws eks update-kubeconfig --name "$EKS_CLUSTER" --region "$AWS_REGION" --kubeconfig "$KUBECONFIG"'
                        }
                    } else {
                        withCredentials([file(credentialsId: 'local-k8s-kubeconfig', variable: 'LOCAL_KUBECONFIG')]) {
                            sh 'cp "$LOCAL_KUBECONFIG" "$KUBECONFIG"'
                        }
                    }
                }
            }
        }

        stage('설정 Secret 갱신') {
            when { expression { params.DEPLOY_MODE == 'push' && params.APPLY_CONFIG_SECRET } }
            steps {
                script {
                    env.MODULE_LIST.split(' ').each { module ->
                        withCredentials([file(credentialsId: "health-mr-${module}-config", variable: 'CONFIG_ZIP')]) {
                            runKubectl("""
                                rm -rf "\$WORKSPACE/.config-${module}"
                                mkdir -p "\$WORKSPACE/.config-${module}"
                                unzip -q -o "\$CONFIG_ZIP" -d "\$WORKSPACE/.config-${module}"
                                CONFIG_DIR="\$WORKSPACE/.config-${module}" SHARED_DIR=/nonexistent bash infra/deploy/k8s/scripts/create-config-secret.sh ${module}
                                rm -rf "\$WORKSPACE/.config-${module}"
                            """)
                        }
                    }
                }
            }
        }

        stage('운영 배포 승인') {
            when { expression { params.DEPLOY_TARGET == 'eks' } }
            steps {
                timeout(time: 30, unit: 'MINUTES') {
                    input message: "Health_mr를 EKS 운영에 배포할까요?\n이미지: ${env.IMAGE_TAG}\n모듈: ${env.MODULE_LIST}\n방식: ${params.DEPLOY_MODE}", ok: '배포 승인'
                }
            }
        }

        stage('배포 (kubectl)') {
            when { expression { params.DEPLOY_MODE == 'push' } }
            steps {
                script {
                    def rivals = env.MODULE_LIST == 'emr-app' ? 'emr-clinical emr-finance emr-support emr-fhir' : 'emr-app'
                    runKubectl("""
                        running="\$(kubectl -n "\$NAMESPACE" get deployment ${rivals} --ignore-not-found -o name)"
                        if [ -n "\$running" ]; then
                          echo "함께 띄우면 예약 작업이 두 번 돕니다. 먼저 내려 주세요: \$running"
                          exit 1
                        fi
                    """)
                    env.DEPLOY_STARTED = 'true'
                    runKubectl('bash infra/deploy/k8s/scripts/release.sh deploy')
                }
            }
        }

        stage('배포 (GitOps 태그 커밋)') {
            when { expression { params.DEPLOY_MODE == 'gitops' } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'github-gitops-token', usernameVariable: 'GIT_USER', passwordVariable: 'GIT_TOKEN')]) {
                    sh '''
                        set +x
                        file="$OVERLAY/kustomization.yaml"
                        for module in $MODULE_LIST; do
                          sed -i -E "s#(newName: ).*health-mr-${module}\\$#\\1${ECR_REGISTRY}/health-mr-${module}#" "$file"
                        done
                        sed -i -E "s#(newTag: ).*#\\1${IMAGE_TAG}#" "$file"
                        git config user.name "health-mr-jenkins"
                        git config user.email "jenkins@localhost"
                        git add "$file"
                        git commit -m "chore(deploy): eks 이미지 태그 ${IMAGE_TAG}"
                        branch="$(git rev-parse --abbrev-ref HEAD)"
                        remote="$(git remote get-url origin | sed -E 's#https://#https://'"${GIT_USER}"':'"${GIT_TOKEN}"'@#')"
                        git push "$remote" "HEAD:${BRANCH_NAME:-$branch}"
                    '''
                }
                echo "ArgoCD 화면에서 ${env.MODULE_LIST == 'emr-app' ? 'health-mr-app-prod' : 'health-mr-prod'} 가 OutOfSync로 바뀌면 승인자가 Sync를 누릅니다."
            }
        }
    }

    post {
        success {
            script { notifyTelegram("✅ Health_mr 배포 성공\n대상: ${params.DEPLOY_TARGET} (${params.DEPLOY_MODE})\n이미지: ${env.IMAGE_TAG}\n모듈: ${env.MODULE_LIST}") }
        }
        failure {
            script {
                def rollback = ''
                if (params.DEPLOY_MODE == 'push' && env.DEPLOY_STARTED == 'true') {
                    echo '배포가 실패해서 배포 전 버전으로 되돌립니다.'
                    try {
                        runKubectl('code=0; bash infra/deploy/k8s/scripts/release.sh rollback || code=$?; echo "$code" > "$WORKSPACE/.release-result"; [ "$code" = 0 ] || [ "$code" = 3 ]')
                        rollback = readFile("${env.WORKSPACE}/.release-result").trim() == '3'
                            ? '\n되돌리기: 적용하기 전에 멈춰 바뀐 것이 없습니다'
                            : '\n되돌리기: 배포 전 버전이 다시 뜬 것까지 확인했습니다'
                    } catch (ignored) {
                        rollback = '\n되돌리기: 실패했습니다. 지금 바로 직접 확인해 주세요'
                    }
                }
                notifyTelegram("❌ Health_mr 배포 실패\n대상: ${params.DEPLOY_TARGET} (${params.DEPLOY_MODE})\n빌드: ${env.BUILD_URL ?: env.BUILD_TAG}${rollback}")
            }
        }
        cleanup {
            sh 'rm -rf "$WORKSPACE/.kube" "$WORKSPACE/.release" "$WORKSPACE/.release-result" "$WORKSPACE"/.config-* || true'
        }
    }
}

def runKubectl(String script) {
    if (params.DEPLOY_TARGET == 'eks') {
        withCredentials([usernamePassword(credentialsId: 'aws-health-mr-deployer', usernameVariable: 'AWS_ACCESS_KEY_ID', passwordVariable: 'AWS_SECRET_ACCESS_KEY')]) {
            sh "set +x\n${script}"
        }
    } else {
        sh "set +x\n${script}"
    }
}

def notifyTelegram(String text) {
    if (!params.SEND_TELEGRAM) {
        return
    }
    try {
        withCredentials([
            string(credentialsId: 'telegram-bot-token', variable: 'TG_TOKEN'),
            string(credentialsId: 'telegram-chat-id', variable: 'TG_CHAT')
        ]) {
            writeFile file: 'telegram-message.txt', text: text, encoding: 'UTF-8'
            sh '''
                set +x
                curl -fsS -X POST "https://api.telegram.org/bot${TG_TOKEN}/sendMessage" \
                  --data-urlencode "chat_id=${TG_CHAT}" \
                  --data-urlencode "text@telegram-message.txt" >/dev/null || true
                rm -f telegram-message.txt
            '''
        }
    } catch (ignored) {
        echo 'Telegram Credentials가 없어 알림을 건너뜁니다.'
    }
}
