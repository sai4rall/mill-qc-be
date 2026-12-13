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

    // Checks GitHub for new commits every 5 minutes. With a GitHub webhook set up (DEPLOY.md) this can go.
    triggers {
        pollSCM('H/5 * * * *')
    }

    parameters {
        booleanParam(name: 'RUN_TESTS', defaultValue: true, description: 'Run the backend tests before building')
        booleanParam(name: 'DEPLOY', defaultValue: true, description: 'Deploy to Kubernetes after pushing the image')
    }

    environment {
        // The Docker registry on the server. Change it here, or set a global variable REGISTRY in
        // Manage Jenkins → System → Global properties.
        REGISTRY   = "${env.REGISTRY ?: 'localhost:5000'}"
        IMAGE_NAME = 'mill-qc-backend'
        NAMESPACE  = 'mill-qc'
        // Jenkins credential (kind "Secret file") holding the kubeconfig of the cluster.
        KUBE_CREDENTIALS = 'kubeconfig'
    }

    stages {
        stage('Version') {
            steps {
                script {
                    def commit = sh(script: 'git rev-parse --short=7 HEAD', returnStdout: true).trim()
                    env.IMAGE = "${env.REGISTRY}/${env.IMAGE_NAME}:${env.BUILD_NUMBER}-${commit}"
                    currentBuild.description = env.IMAGE
                }
                echo "Image: ${env.IMAGE}"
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
                sh 'docker build --pull -t "$IMAGE" .'
            }
        }

        stage('Push image') {
            steps {
                sh 'docker push "$IMAGE"'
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

                        sed "s#__IMAGE__#${IMAGE}#" k8s/backend.yaml | kubectl apply -f -
                        # Shown by "kubectl rollout history" (every build has its own image tag, so pods always restart).
                        kubectl -n "$NAMESPACE" annotate deployment/backend --overwrite \
                            kubernetes.io/change-cause="Jenkins build ${BUILD_NUMBER}: ${IMAGE}"
                        kubectl -n "$NAMESPACE" rollout status deployment/backend --timeout=420s
                    '''
                }
            }
            post {
                failure {
                    // The old version keeps running while a new one is not ready; this removes the failed new one.
                    withCredentials([file(credentialsId: env.KUBE_CREDENTIALS, variable: 'KUBECONFIG')]) {
                        sh '''
                            kubectl -n "$NAMESPACE" get pods -l app=backend -o wide || true
                            kubectl -n "$NAMESPACE" logs deployment/backend --tail=80 || true
                            kubectl -n "$NAMESPACE" rollout undo deployment/backend || true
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
