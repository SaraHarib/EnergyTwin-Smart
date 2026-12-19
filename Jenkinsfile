pipeline {
  agent any
  options { timestamps(); disableConcurrentBuilds() }
  parameters {
    booleanParam(name: 'ENABLE_SONAR', defaultValue: false, description: 'Enable after Sonar setup')
    booleanParam(name: 'ENABLE_DEPLOY', defaultValue: false, description: 'Enable only after local Compose smoke tests')
  }
  stages {
    stage('Checkout') { steps { checkout scm } }
    stage('Java build and tests') {
      steps { script { if (isUnix()) sh 'mvn -B -ntp clean verify'; else bat 'mvn -B -ntp clean verify' } }
    }
    stage('FastAPI tests') {
      steps { dir('ai-inference') { script {
        if (isUnix()) sh 'python3 -m pip install -r requirements-dev.txt && python3 -m pytest -q'
        else bat 'python -m pip install -r requirements-dev.txt && python -m pytest -q'
      } } }
    }
    stage('Frontend build') {
      steps { dir('frontend') { script {
        if (isUnix()) sh 'npm install --no-audit --no-fund && npm run build'
        else bat 'npm install --no-audit --no-fund && npm run build'
      } } }
    }
    stage('SonarQube analysis') {
      when { expression { params.ENABLE_SONAR } }
      steps { withSonarQubeEnv('EnergyTwin-SonarQube') { script {
        if (isUnix()) sh 'mvn -B -ntp sonar:sonar -Dsonar.projectKey=energytwin-smart'
        else bat 'mvn -B -ntp sonar:sonar -Dsonar.projectKey=energytwin-smart'
      } } }
    }
    stage('Quality Gate') {
      when { expression { params.ENABLE_SONAR } }
      steps { timeout(time: 15, unit: 'MINUTES') { waitForQualityGate abortPipeline: true } }
    }
    stage('Local Compose deploy') {
      when { allOf { expression { params.ENABLE_DEPLOY }; anyOf { branch 'main'; branch 'develop' } } }
      steps { script {
        if (isUnix()) sh 'docker compose --env-file .env up -d --build'
        else bat 'docker compose --env-file .env up -d --build'
      } }
    }
  }
}
