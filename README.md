# Solidarité Arrivants — Microservices sur Kubernetes

Plateforme d'entraide qui met en relation des associations d'accueil et des bénévoles.
Projet DevOps (Master MIAGE, Université Paris Cité) : trois microservices Spring Boot
conteneurisés avec Docker, publiés sur Docker Hub et déployés sur Kubernetes (Minikube).

## Architecture

```
                   HTTPS (Istio IngressGateway "solidarite-gateway")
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

  Chaque pod est accompagné d'un proxy Istio (Envoy) : tous les échanges
  entre pods sont chiffrés en mTLS (mode STRICT).
```

| Composant | Rôle | Technologie |
|---|---|---|
| `annuaire/` | Front-office HTML/CSS/JS et API des associations. Appelle `benevoles` en REST (`/api/associations/synthese`) | Spring Boot 4, RestClient |
| `benevoles/` | API des bénévoles. Persiste en base et publie l'événement `BENEVOLE_INSCRIT` | Spring Boot 4, Spring Data JPA, Spring Data Redis |
| `notifications/` | Consomme les événements Redis et les expose sur `/api/notifications` | Spring Boot 4, Spring Data Redis |
| `db-benevoles` | Base de données du service benevoles, stockage persistant | PostgreSQL 16 + PersistentVolumeClaim |
| `redis` | Bus d'événements entre benevoles et notifications | Redis 7 (liste utilisée comme file) |
| `k8s/` | Déploiement et sécurité | Deployments, Services, Secret, RBAC, NetworkPolicy |
| `k8s/istio/` | Service mesh : gateway HTTPS, routage, chiffrement mTLS | Istio Gateway, VirtualService, PeerAuthentication |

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
Prérequis : Docker Desktop avec au moins 12 Go de mémoire, et `istioctl`
(`curl -L https://istio.io/downloadIstio | sh -`, puis ajouter `istio-*/bin` au PATH).

```bash
# 1. Cluster (Calico est nécessaire pour que les NetworkPolicy soient appliquées)
minikube start --driver=docker --memory=8192 --cpus=4 --cni=calico

# 2. Service mesh Istio
istioctl install --set profile=demo -y
kubectl apply -f k8s/istio/00-namespace-injection.yaml   # proxy Istio dans chaque pod

# 3. Application (le Secret TLS est créé dans default)
kubectl apply -f k8s/
kubectl get pods            # attendre que les 5 pods soient Running 2/2

# 4. Certificat HTTPS copié dans le namespace de la gateway Istio
kubectl get secret solidarite-tls -o jsonpath='{.data.tls\.crt}' | base64 -d > /tmp/tls.crt
kubectl get secret solidarite-tls -o jsonpath='{.data.tls\.key}' | base64 -d > /tmp/tls.key
kubectl create secret tls solidarite-tls -n istio-system --cert=/tmp/tls.crt --key=/tmp/tls.key
rm /tmp/tls.crt /tmp/tls.key

# 5. Gateway HTTPS + routage, puis chiffrement mTLS STRICT (en dernier)
kubectl apply -f k8s/istio/10-gateway.yaml
kubectl apply -f k8s/istio/20-mtls-strict.yaml

# 6. Exposer la gateway sur localhost (second terminal, laisser ouvert)
minikube tunnel
```

L'ancien Ingress NGINX, remplacé par la gateway Istio, est conservé dans `k8s/archive/`.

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
kubectl exec -it deploy/redis -c redis -- redis-cli MONITOR

# 5. Preuve du mTLS STRICT : un pod hors maillage est refusé
kubectl create namespace hors-mesh
kubectl run curl-test -n hors-mesh --rm -it --restart=Never --image=curlimages/curl -- \
  sh -c "curl -s -m 5 http://service-benevoles.default:8081/api/benevoles || echo REFUSE_PAR_MTLS"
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
- **HTTPS** sur la gateway Istio (certificat auto-signé pour `localhost`, `k8s/tls-secret.yaml`).
- **mTLS STRICT** (Istio) : tous les échanges entre pods sont chiffrés et authentifiés.
  Un client hors du maillage est refusé (`k8s/istio/20-mtls-strict.yaml`).
- **Secret** Kubernetes pour les identifiants PostgreSQL (`k8s/db-secret.yaml`).
- **RBAC** : ServiceAccount `solidarite-sa` limité à la lecture (`k8s/rbac.yaml`).
- **NetworkPolicy** : PostgreSQL n'accepte que `service-benevoles`, Redis n'accepte que
  `service-benevoles` et `service-notifications` (`k8s/network-policy.yaml`).

## Intégration continue
GitHub Actions (`.github/workflows/ci.yml`) : tests des trois services
(avec PostgreSQL et Redis en conteneurs de service) et construction des trois images Docker.
