pipeline {
  agent any

  tools {
    jdk 'JDK21'
    maven 'maven'
  }

  options {
    timestamps()
    disableConcurrentBuilds()
    skipDefaultCheckout(true)
  }

  parameters {
    booleanParam(
      name: 'ENABLE_SONAR',
      defaultValue: true,
      description: 'Enable SonarQube analysis'
    )
    booleanParam(
      name: 'ENABLE_DEPLOY',
      defaultValue: false,
      description: 'Enable deployment on approved branches'
    )
  }

  stages {

    stage('Tool Install') {
      steps {
        bat 'java -version'
        bat 'mvn -version'
        bat 'python --version'
        bat 'node --version'
        bat 'npm --version'
        bat 'docker version'
      }
    }

    stage('Checkout') {
      steps {
        checkout scm
      }
    }

    stage('Parallel Build and Tests') {

      parallel {

        stage('Meter Service') {
          steps {
            bat 'mvn -B -ntp -f meter-service/pom.xml "-Dmaven.repo.local=%WORKSPACE%\\.ci-m2\\meter" clean verify'
          }
          post {
            always {
              junit testResults: 'meter-service/target/surefire-reports/TEST-*.xml',
                    allowEmptyResults: true
            }
          }
        }

        stage('Forecast Service') {
          steps {
            bat 'mvn -B -ntp -f energy-forecast-service/pom.xml "-Dmaven.repo.local=%WORKSPACE%\\.ci-m2\\forecast" clean verify'
          }
          post {
            always {
              junit testResults: 'energy-forecast-service/target/surefire-reports/TEST-*.xml',
                    allowEmptyResults: true
            }
          }
        }

        stage('Threshold Service') {
          steps {
            bat 'mvn -B -ntp -f threshold-service/pom.xml "-Dmaven.repo.local=%WORKSPACE%\\.ci-m2\\threshold" clean verify'
          }
          post {
            always {
              junit testResults: 'threshold-service/target/surefire-reports/TEST-*.xml',
                    allowEmptyResults: true
            }
          }
        }

        stage('API Gateway') {
          steps {
            bat 'mvn -B -ntp -f api-gateway/pom.xml "-Dmaven.repo.local=%WORKSPACE%\\.ci-m2\\gateway" clean verify'
          }
          post {
            always {
              junit testResults: 'api-gateway/target/surefire-reports/TEST-*.xml',
                    allowEmptyResults: true
            }
          }
        }

        stage('FastAPI') {
          steps {
            dir('ai-inference') {
              bat 'python -m venv .venv'
              bat '.venv\\Scripts\\python.exe -m pip install -r requirements-dev.txt'
              bat '.venv\\Scripts\\python.exe -m pytest -q --junitxml=pytest-results.xml'
            }
          }
          post {
            always {
              junit testResults: 'ai-inference/pytest-results.xml',
                    allowEmptyResults: true
            }
          }
        }

        stage('Frontend Next.js') {
          steps {
            dir('frontend') {
              bat 'npm ci --no-audit --no-fund'
              bat 'npm run build'
              bat 'npm audit --audit-level=high'
            }
          }
        }

        stage('Flutter Mobile') {
          when {
            expression {
              return fileExists('mobile/pubspec.yaml')
            }
          }
          steps {
            dir('mobile') {
              bat 'flutter --version'
              bat 'flutter pub get'
              bat 'flutter analyze'
              bat 'flutter test'
            }
          }
        }
      }
    }

    stage('SonarQube Analysis') {
      when {
        expression { return params.ENABLE_SONAR }
      }

      steps {
        withSonarQubeEnv(
          installationName: 'EnergyTwin-SonarQube',
          credentialsId: 'sonarqube-energytwin-v2'
        ) {
          withCredentials([
            string(
              credentialsId: 'sonarqube-energytwin-v2',
              variable: 'SONAR_TOKEN'
            )
          ]) {
            bat '''@echo off
powershell -NoProfile -NonInteractive -Command "$headers = @{ Authorization = 'Bearer ' + $env:SONAR_TOKEN }; $result = Invoke-RestMethod -Uri 'http://localhost:9999/api/authentication/validate' -Headers $headers; if ($result.valid -ne $true) { throw 'SonarQube authentication was rejected' }; Write-Output 'SonarQube authentication validated'"
'''
            bat 'mvn -B -ntp org.sonarsource.scanner.maven:sonar-maven-plugin:5.9.0.7382:sonar -Dsonar.projectKey=energytwin-smart'
          }
        }
      }
    }

    stage('Quality Gate') {
      when {
        expression { return params.ENABLE_SONAR }
      }
      steps {
        timeout(time: 15, unit: 'MINUTES') {
          waitForQualityGate abortPipeline: true
        }
      }
    }

    stage('Docker Compose Deployment') {
      when {
        allOf {
          expression {
            return params.ENABLE_DEPLOY && params.ENABLE_SONAR
          }
          anyOf {
            branch 'main'
            branch 'develop'
          }
        }
      }
      steps {
        bat 'docker compose --env-file .env -f compose.yml -f infrastructure/models/compose.models.yml -f infrastructure/messaging/compose.rabbitmq.yml config --quiet'
        bat 'docker compose --env-file .env -f compose.yml -f infrastructure/models/compose.models.yml -f infrastructure/messaging/compose.rabbitmq.yml up -d --build'
      }
    }
  }

  post {
    success {
      echo 'ENERGYTWIN CI PIPELINE PASSED'
    }

    failure {
      echo 'ENERGYTWIN CI PIPELINE FAILED'
    }
  }
}