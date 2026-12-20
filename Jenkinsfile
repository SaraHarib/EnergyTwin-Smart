pipeline {
  agent any

  tools {
    jdk 'JDK21'
    maven 'maven'
  }

  options {
    timestamps()
    disableConcurrentBuilds()
  }

  parameters {
    booleanParam(name: 'ENABLE_SONAR', defaultValue: false, description: 'Enable after Jenkins/SonarQube credentials and webhook are configured')
    booleanParam(name: 'ENABLE_DEPLOY', defaultValue: false, description: 'Enable only after branch protection and private environment checks')
  }

  stages {
    stage('Checkout') {
      steps {
        checkout scm
      }
    }

    stage('Verify CI tools') {
      steps {
        bat 'java -version'
        bat 'mvn -version'
        bat 'python --version'
        bat 'node --version'
        bat 'npm --version'
      }
    }

    stage('Java build and tests') {
      steps {
        bat 'mvn -B -ntp clean verify'
      }
    }

    stage('FastAPI tests') {
      steps {
        dir('ai-inference') {
          bat 'python -m venv .venv'
          bat '.venv\\Scripts\\python.exe -m pip install -r requirements-dev.txt'
          bat '.venv\\Scripts\\python.exe -m pytest -q'
        }
      }
    }

    stage('Frontend build and audit') {
      steps {
        dir('frontend') {
          bat 'npm ci --no-audit --no-fund'
          bat 'npm run build'
          bat 'npm audit --audit-level=high'
        }
      }
    }

    stage('SonarQube analysis') {
      when {
        expression { return params.ENABLE_SONAR }
      }
      steps {
        withSonarQubeEnv(installationName: 'EnergyTwin-SonarQube', credentialsId: 'sonarqube-energytwin-v2') {
          withCredentials([string(credentialsId: 'sonarqube-energytwin-v2', variable: 'SONAR_TOKEN')]) {
            // The Maven scanner reads SONAR_TOKEN. Do not put the secret on the command line.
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

    stage('Local Docker Compose deployment') {
      when {
        allOf {
          expression { return params.ENABLE_DEPLOY }
          anyOf {
            branch 'main'
            branch 'develop'
          }
        }
      }
      steps {
        echo 'Deploys only on approved integration branches, with local .env provisioned outside Git'
        bat 'docker compose --env-file .env up -d --build'
      }
    }
  }

  post {
    success {
      echo 'ENERGYTWIN CI PIPELINE PASSED'
    }
    failure {
      echo 'ENERGYTWIN CI PIPELINE FAILED — check the failing stage before merging'
    }
  }
}
