// BPRR IAM CI/CD: build, test, scan, SBOM, publish to Harbor, then GitOps promotion via Argo CD.
pipeline {
  agent { label 'docker' }
  options { timestamps(); disableConcurrentBuilds(); buildDiscarder(logRotator(numToKeepStr: '30')) }
  environment {
    REGISTRY = 'harbor.bprr.tech'
    API_IMAGE = "${REGISTRY}/bprr/iam-api"
    WEB_IMAGE = "${REGISTRY}/bprr/iam-web"
    TAG = "${env.GIT_COMMIT?.take(12)}"
  }
  stages {
    stage('Backend: build and test') {
      agent { docker { image 'maven:3.9-eclipse-temurin-25'; args '-v /var/run/docker.sock:/var/run/docker.sock -v $HOME/.m2:/root/.m2' } }
      steps {
        dir('backend') {
          // Unit, modularity and Testcontainers-based integration tests; CycloneDX SBOM in package phase.
          sh 'mvn -B verify'
        }
      }
      post { always { junit 'backend/target/surefire-reports/*.xml' } }
    }
    stage('Policies: OPA tests') {
      agent { docker { image 'openpolicyagent/opa:1.4.2-static'; args '--entrypoint=' } }
      steps { sh 'opa fmt --fail deploy/opa/policies && opa test deploy/opa/policies -v' }
    }
    stage('Web: lint, test, build') {
      agent { docker { image 'node:22-alpine' } }
      steps {
        dir('web') {
          sh 'npm ci && npm run lint && npm run typecheck && npm test -- --run && npm run build'
        }
      }
    }
    stage('Mobile: lint, test, bundle') {
      agent { docker { image 'node:22' } }
      steps {
        dir('mobile') {
          sh 'npm ci && npm run typecheck && npm run lint && npm test -- --ci --forceExit && npx expo export --platform android --platform ios'
        }
      }
    }
    stage('Dependency and filesystem scan') {
      steps {
        sh 'trivy fs --scanners vuln,secret,misconfig --severity HIGH,CRITICAL --exit-code 1 --ignore-unfixed .'
      }
    }
    stage('Images') {
      steps {
        sh "docker build -t ${API_IMAGE}:${TAG} backend"
        sh "docker build -t ${WEB_IMAGE}:${TAG} web"
        sh "trivy image --severity HIGH,CRITICAL --exit-code 1 --ignore-unfixed ${API_IMAGE}:${TAG}"
        sh "trivy image --severity HIGH,CRITICAL --exit-code 1 --ignore-unfixed ${WEB_IMAGE}:${TAG}"
        sh "trivy image --format cyclonedx --output sbom-web.json ${WEB_IMAGE}:${TAG}"
        archiveArtifacts artifacts: 'backend/target/bom.json,sbom-web.json', fingerprint: true
      }
    }
    stage('Publish') {
      when { branch 'main' }
      steps {
        withCredentials([usernamePassword(credentialsId: 'harbor-robot', usernameVariable: 'HU', passwordVariable: 'HP')]) {
          sh 'echo "$HP" | docker login ${REGISTRY} -u "$HU" --password-stdin'
          sh "docker push ${API_IMAGE}:${TAG} && docker push ${WEB_IMAGE}:${TAG}"
        }
      }
    }
    stage('Promote (GitOps)') {
      when { branch 'main' }
      steps {
        // Argo CD watches deploy/helm; bumping the tag is the only deployment action CI performs.
        sh "sed -i 's/^  tag: .*/  tag: \"${TAG}\"/' deploy/helm/bprr-iam/values.yaml"
        sh 'git commit -am "Deploy ${TAG}" && git push origin HEAD:main'
      }
    }
  }
}
