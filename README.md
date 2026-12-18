# Solidarité Arrivants — Microservices sur Kubernetes

Plateforme d'entraide qui met en relation des associations d'accueil et des bénévoles.
Projet DevOps (Master MIAGE, Université Paris Cité) : trois microservices Spring Boot
conteneurisés avec Docker, publiés sur Docker Hub et déployés sur Kubernetes (Minikube).

## Architecture

```
                         HTTPS (Ingress NGINX "solidarite-gateway")
                                        |
        +-------------------------------+-------------------------------+
        | /                             | /api/benevoles                | /api/notifications
        v                               v                               v
 service-annuaire :8080  --REST-->  service-benevoles :8081       service-notifications :8082
 (front-office + API              |              |                          ^
  associations)                   | JPA          | LPUSH                    | BRPOP
                                  v              v                          |
                          PostgreSQL :5432    Redis :6379  -- file "events:benevoles" --+
                          (PVC 1 Gi)
```

| Composant | Rôle | Technologie |
|---|---|---|
| `annuaire/` | Front-office HTML/CSS/JS et API des associations. Appelle `benevoles` en REST (`/api/associations/synthese`) | Spring Boot 4, RestClient |
| `benevoles/` | API des bénévoles. Persiste en base et publie l'événement `BENEVOLE_INSCRIT` | Spring Boot 4, Spring Data JPA, Spring Data Redis |
| `notifications/` | Consomme les événements Redis et les expose sur `/api/notifications` | Spring Boot 4, Spring Data Redis |
| `db-benevoles` | Base de données du service benevoles, stockage persistant | PostgreSQL 16 + PersistentVolumeClaim |
| `redis` | Bus d'événements entre benevoles et notifications | Redis 7 (liste utilisée comme file) |
| `k8s/` | Déploiement, gateway et sécurité | Deployments, Services, Ingress TLS, Secret, RBAC, NetworkPolicy |

### Modes de communication
- **Synchrone (REST)** : `service-annuaire` → `GET http://service-benevoles:8081/api/benevoles`
  (nom DNS du Service Kubernetes).
- **Asynchrone (événements)** : `service-benevoles` → `LPUSH events:benevoles` → Redis →
  `BRPOP events:benevoles` → `service-notifications`.

## Images Docker Hub
- `quelebara/service-annuaire:latest`
- `quelebara/service-benevoles:latest`
- `quelebara/service-notifications:latest`

Construction et publication (multi-architecture, compatible Mac Apple Silicon et cloud) :

```bash
docker buildx build --platform linux/amd64,linux/arm64 -t quelebara/service-annuaire:latest --push ./annuaire
docker buildx build --platform linux/amd64,linux/arm64 -t quelebara/service-benevoles:latest --push ./benevoles
docker buildx build --platform linux/amd64,linux/arm64 -t quelebara/service-notifications:latest --push ./notifications
```

## Lancement local sans Kubernetes

```bash
docker compose up --build
```
Front-office : http://localhost:8080

## Déploiement sur Kubernetes (Minikube)

```bash
minikube start --driver=docker --memory=8192 --cpus=4 --cni=calico
minikube addons enable ingress
# Attendre que le contrôleur Ingress soit prêt, sinon la ressource Ingress est refusée
kubectl wait --namespace ingress-nginx --for=condition=ready pod \
  --selector=app.kubernetes.io/component=controller --timeout=180s
kubectl apply -f k8s/
kubectl get pods            # attendre que les 5 pods soient Running 1/1
kubectl get ingress         # solidarite-gateway doit apparaître
minikube tunnel             # dans un second terminal, laisser ouvert
```

L'option `--cni=calico` est nécessaire pour que les NetworkPolicy soient appliquées.

Limite connue : le service notifications garde les événements reçus en mémoire.
Ils sont perdus si son pod redémarre (les inscriptions restent, elles, en base PostgreSQL).

## Démonstration

```bash
# 1. Communication REST entre annuaire et benevoles
curl -k https://localhost/api/associations/synthese

# 2. Inscription d'un bénévole : persistance PostgreSQL + événement Redis
curl -k -X POST https://localhost/api/benevoles \
  -H 'Content-Type: application/json' -d '{"nom":"Amina","role":"Traduction"}'

# 3. Réception de l'événement par le service notifications
curl -k https://localhost/api/notifications
kubectl logs deploy/service-notifications --tail=20

# 4. Observer le bus Redis en direct (avant l'étape 2, dans un autre terminal)
kubectl exec -it deploy/redis -- redis-cli MONITOR
```

Front-office : https://localhost (certificat auto-signé, à accepter dans le navigateur).

## Endpoints (via la gateway https://localhost)
| Méthode | Chemin | Service |
|---|---|---|
| GET | `/` | Front-office (annuaire) |
| GET, POST, PUT, DELETE | `/api/associations` | annuaire |
| GET | `/api/associations/synthese` | annuaire → benevoles (REST) |
| GET, POST | `/api/benevoles` | benevoles (PostgreSQL + événement Redis) |
| GET | `/api/notifications` | notifications (événements reçus) |

## Sécurité
- **HTTPS** sur l'Ingress (`k8s/tls-secret.yaml`, certificat auto-signé pour `localhost`).
- **Secret** Kubernetes pour les identifiants PostgreSQL (`k8s/db-secret.yaml`).
- **RBAC** : ServiceAccount `solidarite-sa` limité à la lecture (`k8s/rbac.yaml`).
- **NetworkPolicy** : PostgreSQL n'accepte que `service-benevoles`, Redis n'accepte que
  `service-benevoles` et `service-notifications` (`k8s/network-policy.yaml`).

## Intégration continue
GitHub Actions (`.github/workflows/ci.yml`) : tests des trois services
(avec PostgreSQL et Redis en conteneurs de service) et construction des trois images Docker.
