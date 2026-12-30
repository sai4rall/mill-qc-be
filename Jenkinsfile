// Backend pipeline: test → build image → push to the registry → deploy to Kubernetes (namespace mill-qc).
// Set-up of the server, Jenkins and the cluster: DEPLOY.md.
//
// Needs on the Jenkins machine: docker (the jenkins user in the "docker" group) and kubectl.
// Java and Maven are NOT needed there: the tests run in a maven container.
pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 30, unit: 'MINUTES')
    }

    // No automatic triggers: the server has only an internal IP, so builds are started by hand
    // (Jenkins → job → Build with Parameters). Each build pulls the latest code from GitHub.

    parameters {
        booleanParam(name: 'RUN_TESTS', defaultValue: true, description: 'Run the backend tests before building')
        booleanParam(name: 'DEPLOY', defaultValue: true, description: 'Deploy to Kubernetes after pushing the image')
    }

    environment {
        // The Docker registry on the server. Change it here, or set a global variable REGISTRY in
        // Manage Jenkins → System → Global properties.
        REGISTRY   = "${env.REGISTRY ?: 'localhost:5000'}"
        // Image, Deployment, Service and pods are all called qc-backend.
        IMAGE_NAME = 'qc-backend'
        NAMESPACE  = 'mill-qc'
        // Jenkins credential (kind "Secret file") holding the kubeconfig of the cluster.
        KUBE_CREDENTIALS = 'kubeconfig'
    }

    stages {
        stage('Version') {
            steps {
                script {
                    // The release version is <version> of qc-backend in pom.xml: raise it there for every release.
                    env.APP_VERSION = sh(script: '''grep -A1 '<artifactId>qc-backend</artifactId>' pom.xml | sed -n 's:.*<version>\\(.*\\)</version>.*:\\1:p\'''',
                                         returnStdout: true).trim()
                    if (!(env.APP_VERSION ==~ /\d+\.\d+\.\d+[0-9A-Za-z.-]*/)) {
                        error "Could not read the version of qc-backend from pom.xml (got '${env.APP_VERSION}')"
                    }
                    env.APP_COMMIT = sh(script: 'git rev-parse --short=7 HEAD', returnStdout: true).trim()
                    // Every build gets its own tag (version-build-commit), so a deployment always names exactly one
                    // build; the plain version tag (e.g. qc-backend:1.0.0) is moved to the newest build of that version.
                    env.IMAGE_TAG = "${env.APP_VERSION}-${env.BUILD_NUMBER}-${env.APP_COMMIT}"
                    env.IMAGE = "${env.REGISTRY}/${env.IMAGE_NAME}:${env.IMAGE_TAG}"
                    env.IMAGE_VERSION = "${env.REGISTRY}/${env.IMAGE_NAME}:${env.APP_VERSION}"
                    currentBuild.displayName = "#${env.BUILD_NUMBER} ${env.APP_VERSION}"
                    currentBuild.description = env.IMAGE
                }
                echo "Image: ${env.IMAGE} (also ${env.IMAGE_VERSION})"
            }
        }

        stage('Test') {
            when { expression { params.RUN_TESTS } }
            steps {
                // Runs as the jenkins user (files in the workspace stay deletable); Maven downloads are kept
                // between builds in ~/.cache/mill-qc-m2 of the jenkins user.
                sh '''
                    mkdir -p "$HOME/.cache/mill-qc-m2"
                    docker run --rm \
                        -u "$(id -u):$(id -g)" \
                        -e HOME=/tmp \
                        -v "$HOME/.cache/mill-qc-m2:/m2" \
                        -v "$PWD:/src" -w /src \
                        maven:3.9-eclipse-temurin-21 \
                        mvn -B -q -Dmaven.repo.local=/m2 test
                '''
            }
            post {
                always {
                    junit allowEmptyResults: true, testResults: 'target/surefire-reports/*.xml'
                }
            }
        }

        stage('Build image') {
            steps {
                // The build number, commit and image go into the image: GET /actuator/version shows them.
                sh '''
                    docker build --pull \
                        --build-arg APP_VERSION="$APP_VERSION" \
                        --build-arg APP_BUILD="$BUILD_NUMBER" \
                        --build-arg APP_COMMIT="$APP_COMMIT" \
                        --build-arg APP_IMAGE="$IMAGE" \
                        -t "$IMAGE" -t "$IMAGE_VERSION" .
                '''
            }
        }

        stage('Push image') {
            steps {
                sh '''
                    docker push "$IMAGE"
                    docker push "$IMAGE_VERSION"
                '''
            }
        }

        stage('Deploy') {
            when { expression { params.DEPLOY } }
            steps {
                withCredentials([file(credentialsId: env.KUBE_CREDENTIALS, variable: 'KUBECONFIG')]) {
                    sh '''
                        set -e
                        kubectl apply -f k8s/namespace.yaml
                        # Passwords are never in git: the Secret is created once with k8s/create-secret.sh (DEPLOY.md, step 4).
                        if ! kubectl -n "$NAMESPACE" get secret qc-secrets >/dev/null 2>&1; then
                            echo "The Secret qc-secrets is missing in namespace $NAMESPACE. Create it first on the server: ./k8s/create-secret.sh (DEPLOY.md, step 4)."
                            exit 1
                        fi
                        # The database is not deployed here: the backend uses an existing PostgreSQL (DB_URL in the Secret).
                        if [ -z "$(kubectl -n "$NAMESPACE" get secret qc-secrets -o jsonpath='{.data.DB_URL}')" ]; then
                            echo "The Secret qc-secrets has no DB_URL yet. Add the database address on the server: ./k8s/create-secret.sh --update (DEPLOY.md, step 4)."
                            exit 1
                        fi
                        kubectl apply -f k8s/config.yaml
                        # Log files on the node's disk (/var/log/mill-qc/qc-backend) and their nightly clean-up.
                        kubectl apply -f k8s/logs.yaml

                        # Once: the Deployment and Service used to be called "backend". The Service must go before the
                        # new one can take NodePort 30002 (the API is away until the new pod is ready, this one time).
                        kubectl -n "$NAMESPACE" delete deployment/backend service/backend --ignore-not-found

                        sed -e "s#__IMAGE__#${IMAGE}#" -e "s#__VERSION__#${IMAGE_TAG}#" k8s/backend.yaml | kubectl apply -f -
                        # Shown by "kubectl rollout history" (every build has its own image tag, so pods always restart).
                        kubectl -n "$NAMESPACE" annotate deployment/qc-backend --overwrite \
                            kubernetes.io/change-cause="Jenkins build ${BUILD_NUMBER}: ${IMAGE}"
                        kubectl -n "$NAMESPACE" rollout status deployment/qc-backend --timeout=420s
                    '''
                }
            }
            post {
                failure {
                    // The old version keeps running while a new one is not ready; this removes the failed new one.
                    withCredentials([file(credentialsId: env.KUBE_CREDENTIALS, variable: 'KUBECONFIG')]) {
                        sh '''
                            kubectl -n "$NAMESPACE" get pods -l app=qc-backend -o wide || true
                            kubectl -n "$NAMESPACE" logs deployment/qc-backend --tail=80 || true
                            kubectl -n "$NAMESPACE" rollout undo deployment/qc-backend || true
                        '''
                    }
                }
            }
        }
    }

    post {
        success {
            echo "Deployed ${env.IMAGE}"
        }
        always {
            // Keep the Jenkins machine's disk from filling up with old images.
            sh 'docker image prune -f --filter "until=168h" >/dev/null 2>&1 || true'
        }
    }
}
