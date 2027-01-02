// Each independent scanner waits for its own Quality Gate. A shared
// waitForQualityGate step would be ambiguous for concurrent analyses.
def withAnalysisCredentials(Closure body) {
  withSonarQubeEnv(
    installationName: 'EnergyTwin-SonarQube',
    credentialsId: 'sonarqube-energytwin-microservices',
    envOnly: true
  ) {
    withCredentials([
      string(credentialsId: 'sonarqube-energytwin-microservices', variable: 'SONAR_TOKEN')
    ]) {
      body()
    }
  }
}

def analyzeJava(String module, String cache, String projectKey) {
  dir(module) {
    withAnalysisCredentials {
      bat """@echo off
mvn -B -ntp "-Dmaven.repo.local=%WORKSPACE%/.ci-m2/${cache}" org.sonarsource.scanner.maven:sonar-maven-plugin:5.9.0.7382:sonar "-Dsonar.projectKey=${projectKey}" "-Dsonar.projectName=${projectKey}" -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml -Dsonar.qualitygate.wait=true -Dsonar.qualitygate.timeout=900
"""
    }
  }
}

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

    stage('Build and SonarQube') {

      parallel {

        stage('Meter Service') {
          stages {
            stage('Build Meter Service') {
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
            stage('SonarQube Analysis Meter Service') {
              when {
                expression { return params.ENABLE_SONAR }
              }
              steps {
                script {
                  analyzeJava('meter-service', 'meter', 'energytwin-meter-service')
                }
              }
            }
          }
        }

        stage('Forecast Service') {
          stages {
            stage('Build Forecast Service') {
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
            stage('SonarQube Analysis Forecast Service') {
              when {
                expression { return params.ENABLE_SONAR }
              }
              steps {
                script {
                  analyzeJava('energy-forecast-service', 'forecast', 'energytwin-energy-forecast-service')
                }
              }
            }
          }
        }

        stage('Threshold Service') {
          stages {
            stage('Build Threshold Service') {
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
            stage('SonarQube Analysis Threshold Service') {
              when {
                expression { return params.ENABLE_SONAR }
              }
              steps {
                script {
                  analyzeJava('threshold-service', 'threshold', 'energytwin-threshold-service')
                }
              }
            }
          }
        }

        stage('API Gateway') {
          stages {
            stage('Build API Gateway') {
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
            stage('SonarQube Analysis API Gateway') {
              when {
                expression { return params.ENABLE_SONAR }
              }
              steps {
                script {
                  analyzeJava('api-gateway', 'gateway', 'energytwin-api-gateway')
                }
              }
            }
          }
        }

        stage('FastAPI') {
          stages {
            stage('Test FastAPI') {
              steps {
                dir('ai-inference') {
                  bat 'python -m venv .venv'
                  bat '.venv\\Scripts\\python.exe -m pip install -r requirements-dev.txt'
                  bat '.venv\\Scripts\\python.exe -m pip install coverage==7.8.2'
                  bat '.venv\\Scripts\\python.exe -m coverage erase'
                  bat '.venv\\Scripts\\python.exe -m coverage run --source=app -m pytest -q --junitxml=pytest-results.xml'
                  bat '.venv\\Scripts\\python.exe -m coverage xml -o coverage.xml'
                }
              }
              post {
                always {
                  junit testResults: 'ai-inference/pytest-results.xml',
                        allowEmptyResults: true
                }
              }
            }
            stage('SonarQube Analysis FastAPI') {
              when {
                expression { return params.ENABLE_SONAR }
              }
              steps {
                script {
                  def scannerHome = tool 'SonarScanner'
                  dir('ai-inference') {
                    withEnv(["SONAR_SCANNER_HOME=${scannerHome}"]) {
                      withAnalysisCredentials {
                        bat '''@echo off
call "%SONAR_SCANNER_HOME%\\bin\\sonar-scanner.bat" ^
  -Dsonar.projectKey=energytwin-ai-inference ^
  -Dsonar.projectName=EnergyTwin-AI-Inference ^
  -Dsonar.sources=app ^
  -Dsonar.python.coverage.reportPaths=coverage.xml ^
  -Dsonar.qualitygate.wait=true ^
  -Dsonar.qualitygate.timeout=900
'''
                      }
                    }
                  }
                }
              }
            }
          }
        }

        stage('Frontend Next.js') {
          stages {
            stage('Build Frontend Next.js') {
              steps {
                dir('frontend') {
                  bat 'npm ci --no-audit --no-fund'
                  bat 'npm run build'
                  bat 'npm audit --audit-level=high'
                }
              }
            }
            stage('SonarQube Analysis Frontend Next.js') {
              when {
                expression { return params.ENABLE_SONAR }
              }
              steps {
                script {
                  def scannerHome = tool 'SonarScanner'
                  dir('frontend') {
                    withEnv(["SONAR_SCANNER_HOME=${scannerHome}"]) {
                      withAnalysisCredentials {
                        bat '''@echo off
call "%SONAR_SCANNER_HOME%\\bin\\sonar-scanner.bat" ^
  -Dsonar.projectKey=energytwin-frontend ^
  -Dsonar.projectName=EnergyTwin-Frontend ^
  -Dsonar.sources=. ^
  "-Dsonar.exclusions=**/node_modules/**,**/.next/**,**/.scannerwork/**,**/out/**,**/coverage/**,**/next-env.d.ts" ^
  -Dsonar.qualitygate.wait=true ^
  -Dsonar.qualitygate.timeout=900
'''
                      }
                    }
                  }
                }
              }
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