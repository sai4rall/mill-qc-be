# Deploying with Jenkins to Kubernetes

One Ubuntu machine (production: **192.168.0.247**, single-node Kubernetes) runs Jenkins, Docker, a Docker registry and Kubernetes. Two Jenkins jobs, one per repository:

| Job | Repository | Builds | Deploys (namespace `mill-qc`) |
|---|---|---|---|
| `mill-qc-backend` | https://github.com/sai4rall/mill-qc-be.git | image `qc-backend` | namespace, config, log volume, Deployment + Service `qc-backend` (uses an existing PostgreSQL) |
| `mill-qc-web` | https://github.com/sai4rall/mill-qc.git | image `qc-ui` (nginx + built app) | log volume, Deployment + Service `qc-ui`, open on port **30088** |

Each job: tests (inside Docker containers, so Java, Maven and Node are not needed on the machine) → builds the image →
pushes it to the registry as `<version>-<build number>-<commit>` (e.g. `qc-backend:1.0.0-42-abc1234`) and as
`<version>` (`qc-backend:1.0.0`, moved to the newest build of that version) → applies the manifests (`k8s/`) → waits until the new version
is running. If the new version does not start, the old one keeps running and the job fails and undoes the change.

Passwords are never in git: they live in a Kubernetes Secret you create once (step 4).

Run every command below on that machine (`ssh <user>@192.168.0.247`).

## 1. Check what is installed

```bash
docker info --format '{{.ServerVersion}}'           # Docker works
curl -s http://localhost:5000/v2/_catalog            # the registry answers: {"repositories":[...]}
kubectl get nodes -o wide                            # the node is Ready; note the CONTAINER-RUNTIME column
kubectl get storageclass                             # one should be marked (default)
```

## 2. Let Jenkins use Docker and the cluster

```bash
sudo usermod -aG docker jenkins          # the jenkins user may run docker
sudo systemctl restart jenkins
sudo -u jenkins docker ps                # must work without sudo
sudo -u jenkins kubectl version --client # kubectl is on the PATH for jenkins
```

## 3. Let Kubernetes pull from the local registry

Docker pushes to `localhost:5000` over plain HTTP without extra set-up, but the Kubernetes runtime must be told
that this registry has no HTTPS. Which file depends on the cluster (the CONTAINER-RUNTIME column from step 1):

**k3s** — create `/etc/rancher/k3s/registries.yaml`, then `sudo systemctl restart k3s`:
```yaml
mirrors:
  "localhost:5000":
    endpoint:
      - "http://localhost:5000"
```

**kubeadm with containerd** — create `/etc/containerd/certs.d/localhost:5000/hosts.toml`:
```toml
server = "http://localhost:5000"

[host."http://localhost:5000"]
  capabilities = ["pull", "resolve"]
```
then make sure `/etc/containerd/config.toml` has, under `[plugins."io.containerd.grpc.v1.cri".registry]`,
`config_path = "/etc/containerd/certs.d"`, and run `sudo systemctl restart containerd`.

**minikube / kind** — these run the cluster in their own container or VM, where `localhost:5000` is not your
registry. Use the server's private IP instead (for example `172.31.x.x:5000`) as `REGISTRY` in both Jenkinsfiles
(or as a Jenkins global variable, step 5), and add it to Docker's `insecure-registries` in `/etc/docker/daemon.json`.

Test it (after the first backend build has pushed an image):
```bash
kubectl run pull-test --rm -it --restart=Never --image=localhost:5000/mill-qc-backend:<tag> -- true
```

## 4. Create the Secret with the passwords (once)

The pipeline does **not** deploy a database. The backend connects to an existing PostgreSQL 17 (on this server,
another machine or RDS). Prepare it first: an empty database (e.g. `qc_db`) and a user that owns it; the backend
creates every table itself at the first start. It must accept connections from the pods: use the server's private
IP in the address, never `localhost` (inside a pod that is the pod itself); for a PostgreSQL on this machine set
`listen_addresses` in `postgresql.conf` and allow the pod network in `pg_hba.conf`.

All passwords live in one Kubernetes Secret, `qc-secrets`, in namespace `mill-qc`. Never in git, never in Jenkins.
Create it with the script in this repository (on the server, where `kubectl` works):

```bash
git clone https://github.com/sai4rall/mill-qc-be.git && cd mill-qc-be
./k8s/create-secret.sh
```

| Key | Where it comes from |
|---|---|
| `DB_URL` | typed in: the database address, e.g. `jdbc:postgresql://172.31.x.x:5432/qc_db` |
| `DB_USERNAME` | typed in (default `qc`) |
| `DB_PASSWORD` | typed in (hidden) |
| `JWT_SECRET` | generated (64 characters) |
| `SEED_DEV_ADMIN_PASSWORD`, `SEED_ADMIN_PASSWORD`, `SEED_QC_PASSWORD`, `SEED_VIEWER_PASSWORD` | the first password of `devadmin`, `admin`, `qc`, `viewer`: typed in (hidden, at least 8 characters, twice) or left empty to generate one |

Generated starter passwords are printed **once** at the end: write them down. Each account must choose its own
password at the first sign-in.

- Run it again: it does nothing when the Secret is already there. `--show` lists its keys (never the values).
- `--update` asks again for the database connection (Enter keeps each current value) and new starter passwords,
  keeps the JWT secret and restarts the backend. Starter passwords only matter while the database is new; for
  existing accounts use Users → Reset password in the app. Changing `JWT_SECRET` signs everyone out.
- To start over: `kubectl delete namespace mill-qc`, then run the script again (the database itself is untouched).

Then set the address people will use in `k8s/config.yaml` (`PUBLIC_URL`, e.g. `http://<public IP or name>:30088`)
and commit it.

## 5. Set up Jenkins

1. **Plugins** (Manage Jenkins → Plugins): *Pipeline*, *Git*, *Credentials Binding*, *Timestamper*, *JUnit*
   (all part of the suggested plugins).
2. **kubeconfig credential** (Manage Jenkins → Credentials → System → Global → Add credentials):
   kind **Secret file**, ID **`kubeconfig`**, file:
   - k3s: `/etc/rancher/k3s/k3s.yaml`
   - kubeadm: `/etc/kubernetes/admin.conf` (or `~/.kube/config` of the user that set up the cluster)

   Copy it to your PC first (`sudo cat … > kubeconfig`), upload it, then delete the copy.
3. **GitHub access**: if the repositories are private, add a credential of kind *Username with password*
   (your GitHub user + a personal access token with read access to the two repositories).
4. **Registry** (only if it is not `localhost:5000`): Manage Jenkins → System → Global properties → Environment
   variables → `REGISTRY` = `host:port`.
5. **Two jobs**: New Item → *Pipeline* → name `mill-qc-backend`:
   - Pipeline → Definition: *Pipeline script from SCM*, SCM *Git*,
     URL `https://github.com/sai4rall/mill-qc-be.git`, credentials from 3, branch `*/main`, Script path `Jenkinsfile`.
   - Save, then **Build Now** once (the first run also reads the job's parameters and the 5-minute check for new
     commits from the Jenkinsfile).

   Repeat with name `mill-qc-web` and URL `https://github.com/sai4rall/mill-qc.git`.

## 6. First deployment

1. Run **mill-qc-backend** (deploys the backend; its first start creates all tables in the database,
   which can take a minute or two).
2. Run **mill-qc-web**. The two jobs do not depend on each other: the web app can also be deployed first or alone.
   Its pages then load, and anything that needs the server (signing in) fails until the backend is running.
3. In the server's firewall, allow inbound TCP **30088** (only from the addresses that should reach the app).
   The backend is also a NodePort, **30002** (API and the actuator endpoints below, e.g. for an outside
   Prometheus): open it only to the addresses that need it, or not at all.
4. Open `http://<server>:30088` and sign in as `devadmin` with the password from step 4.

```bash
kubectl -n mill-qc get pods,svc            # everything Running
kubectl -n mill-qc logs deploy/qc-backend  # backend log
```

Builds are started by hand: open the job in Jenkins and click **Build with Parameters**. Each build pulls the
latest `main` from GitHub. There is no automatic trigger, because the server has only an internal IP (GitHub
cannot reach it for webhooks).

## Day to day

| Task | Command |
|---|---|
| What is running | `kubectl -n mill-qc get pods -o wide` |
| Which version runs | `kubectl -n mill-qc get pods -L app.kubernetes.io/version` · `curl http://<server>:30002/actuator/version` · `http://<server>:30088/version.json` · bottom of the app's menu |
| Versions deployed | `kubectl -n mill-qc rollout history deploy/qc-backend` (same for `deploy/qc-ui`) |
| Go back one version | `kubectl -n mill-qc rollout undo deploy/qc-backend` |
| Backend log | `kubectl -n mill-qc logs deploy/qc-backend --tail=200 -f`, or the files in `/var/log/mill-qc/qc-backend/` on the server |
| Release a new version | raise `<version>` in pom.xml (backend) / `"version"` in package.json (frontend), push, run the job |
| Change a setting | edit `k8s/config.yaml`, push, let the backend job run |

Back up the database where it runs (`pg_dump`, or RDS snapshots); it is not part of the cluster.

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `permission denied … docker.sock` in Jenkins | step 2 (jenkins in the docker group, Jenkins restarted) |
| Pod `ErrImagePull` / `http: server gave HTTP response to HTTPS client` | step 3 |
| Job stops at "The Secret qc-secrets has no DB_URL yet" | `./k8s/create-secret.sh --update` and enter the database address |
| Backend not Ready, log shows `Connection refused` / `password authentication failed` | wrong `DB_URL` / user / password (`--update`), or PostgreSQL does not accept connections from the pods (step 4) |
| Job stops at "The Secret qc-secrets is missing" | step 4 |
| Backend restarts with `JWT_SECRET must be set in production` | `JWT_SECRET` missing or shorter than 32 characters in the Secret |
| Page opens but sign-in says the server cannot be reached | backend not deployed or not Ready yet: `kubectl -n mill-qc get pods`, then its log |

## Notes

- Wrong passwords never lock an account, and one account may be signed in on several browsers at once. Use strong
  passwords, and keep port 30088 open only to the addresses that need it.
- HTTPS is not set up yet (passwords cross the network unencrypted). Put a load balancer with a certificate in front
  of port 30088, or add an Ingress controller with cert-manager, before real use.
- The `kubeconfig` credential is the cluster admin's. For less access, create a service account limited to the
  `mill-qc` namespace and use its kubeconfig instead (then create the namespace and the two PersistentVolumes —
  cluster-wide objects — by hand, and remove those `kubectl apply` lines from the Jenkinsfiles).
- Renamed on 30 Dec 2026: Deployments/Services `backend` → `qc-backend`, `web` → `qc-ui`, ConfigMap `web-config` →
  `qc-ui-config`, images `mill-qc-backend` → `qc-backend`, `mill-qc-web` → `qc-ui`. The first build of each job after
  that deletes the old objects (the app is away for a minute or two, once); the Jenkins job names stay.

## Monitoring and versions

The backend's actuator endpoints are read-only and open without signing in on port 30002 (and inside the cluster on
`qc-backend:3002`); the website (30088) does not pass them on.

| Endpoint | |
|---|---|
| `/actuator/health`, `/health/liveness`, `/health/readiness` | `UP`/`DOWN` (readiness includes the database); used by the Kubernetes probes |
| `/actuator/version` | `{application, version, build, commit, image, builtAt, java}` — which backend build is running |
| `/actuator/info` | version from pom.xml and build info |
| `/actuator/metrics`, `/actuator/metrics/<name>` | every metric by name, e.g. `/actuator/metrics/qc.errors?tag=status:500` |
| `/actuator/prometheus` | everything for Prometheus (pods carry the `prometheus.io/*` annotations) |

Metrics: HTTP requests with response-time histograms, JVM (memory, GC, threads, classes), process and host CPU, disk,
uptime, database pool (`hikaricp_*`), Tomcat, log lines per level (`logback_events_total`) and our own
**`qc_errors_total`**: every error the API answers, tagged `status`, `outcome` (CLIENT_ERROR / SERVER_ERROR),
`exception` (exception class, or for refused sign-ins/sessions a reason such as `SessionExpired`, `NotSignedIn`,
`ScreenSwitchedOff`), `method` and `uri` (the route, e.g. `/api/rice-reports/{id}`). Alert e.g. on
`increase(qc_errors_total{outcome="SERVER_ERROR"}[5m]) > 0`.

The frontend's version is in `/version.json`, at the bottom of the menu (`v1.0.0 · 42 · abc1234`) and in every
access-log line (`service.version`).

## Logs (JSON, on the server's disk, for Kibana)

| | Files on 192.168.0.247 | Content |
|---|---|---|
| Backend | `/var/log/mill-qc/qc-backend/<pod>.log` (+ rolled `*.gz`) | Spring Boot log, Elastic Common Schema (ECS) JSON: `@timestamp`, `log.level`, `log.logger`, `message`, `error.type/message/stack_trace`, `service.name/version/environment/node.name`; for requests `trace.id` (UUID), `http.request.method`, `url.path`, `user.name`, `organization.id` |
| Web | `/var/log/mill-qc/qc-ui/<pod>-access-<day>.log` | nginx access log, ECS-style JSON: `trace.id` (UUID), `url.path`, `http.request.method`, `http.response.status_code`, `url.original`, `client.ip`, `user_agent.original`, `nginx.request_time`, `nginx.upstream.*` |

- The same JSON also goes to stdout (`kubectl logs`). One JSON object per line; Filebeat can read the files with the
  `filestream` input and the `ndjson` parser (`/var/log/mill-qc/*/*.log`), no ingest pipeline needed.
- Every request gets a UUID trace id in nginx. It is on the request's access-log line and, sent as `X-Trace-Id`,
  on every backend log line of that request, so in Kibana `trace.id : "<uuid>"` shows the whole request. API answers
  return it in the `X-Trace-Id` header. Backend lines outside a request (start-up) have no trace id; each run of the
  minute session sweep has its own (`event.action: session-sweep`).
- Each pod writes its own file. The backend rolls daily and at 50 MB, keeps 30 days and at most 2 GB
  (`LOG_MAX_FILE_SIZE`, `LOG_MAX_HISTORY`, `LOG_TOTAL_SIZE_CAP`); nginx starts a new file each day. The CronJobs
  `qc-backend-log-cleanup` and `qc-ui-log-cleanup` delete files older than 30 days every night.
- Stored through PersistentVolumes `qc-backend-logs` / `qc-ui-logs` (hostPath, `Retain`: files stay when the app is
  removed). They point at the node the pods run on — fine on this single-node cluster; with more nodes, pin the pods
  to one node or move the volumes to network storage.
- 4xx answers are logged as one INFO line (401 and 404 at DEBUG) with the message the user saw, never the rejected
  input; 5xx are logged at ERROR with the stack trace. Raise detail with `LOG_LEVEL=DEBUG` in `k8s/config.yaml`.
