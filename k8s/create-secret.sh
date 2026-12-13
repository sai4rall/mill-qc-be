#!/usr/bin/env bash
# Creates the Kubernetes Secret "qc-secrets" that holds every password of the app. Run it once on the server
# (where kubectl works), before the first Jenkins build:
#
#   ./k8s/create-secret.sh            create it (does nothing if it already exists)
#   ./k8s/create-secret.sh --update   change the database connection and starter passwords; keeps the JWT secret
#   ./k8s/create-secret.sh --show     list the keys (never the values)
#
# What goes in:
#   DB_URL             the existing PostgreSQL the backend uses, e.g. jdbc:postgresql://10.0.1.25:5432/qc_db
#                      (not deployed by the pipeline; the database must exist and accept connections from the pods).
#   DB_USERNAME        its user (default qc).
#   DB_PASSWORD        its password, typed in (hidden).
#   JWT_SECRET         generated. Signs the sign-in tokens; changing it signs everyone out.
#   SEED_*_PASSWORD    the first password of devadmin, admin, qc and viewer. Typed in (hidden), or left empty to
#                      generate one, shown once at the end. Used only when the database is new (the accounts are
#                      created at the first start); each account must choose its own password at the first sign-in.
#
# Nothing is written to the shell history or left on disk. Environment: NAMESPACE (default mill-qc).
set -euo pipefail

NAMESPACE="${NAMESPACE:-mill-qc}"
NAME=qc-secrets
MODE="${1:-create}"

command -v kubectl >/dev/null || { echo "kubectl is not installed or not on the PATH." >&2; exit 1; }
command -v openssl >/dev/null || { echo "openssl is not installed (sudo apt-get install -y openssl)." >&2; exit 1; }
kubectl get nodes >/dev/null 2>&1 || { echo "kubectl cannot reach the cluster (check KUBECONFIG)." >&2; exit 1; }

exists() { kubectl -n "$NAMESPACE" get secret "$NAME" >/dev/null 2>&1; }
current() { kubectl -n "$NAMESPACE" get secret "$NAME" -o "jsonpath={.data.$1}" | base64 -d; }

case "$MODE" in
  --show)
    exists || { echo "No Secret $NAME in namespace $NAMESPACE yet."; exit 1; }
    kubectl -n "$NAMESPACE" get secret "$NAME" -o go-template='{{range $k, $v := .data}}{{$k}}{{"\n"}}{{end}}'
    exit 0 ;;
  --update)
    exists || { echo "No Secret $NAME in namespace $NAMESPACE yet: run without --update first." >&2; exit 1; } ;;
  create)
    if exists; then
      echo "The Secret $NAME already exists in namespace $NAMESPACE. Nothing changed."
      echo "Use --update to change the starter passwords, --show to list its keys."
      exit 0
    fi ;;
  *)
    echo "Usage: $0 [--update | --show]" >&2; exit 2 ;;
esac

# A password without look-alike characters (0 O o 1 l I i), easy to read out and type.
generate() {
  LC_ALL=C tr -dc 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$!' < /dev/urandom | head -c "${1:-14}" || true
}

if [ "$MODE" = "--update" ]; then
  JWT_SECRET="$(current JWT_SECRET)"
  OLD_DB_URL="$(current DB_URL || true)"; OLD_DB_USERNAME="$(current DB_USERNAME || true)"; OLD_DB_PASSWORD="$(current DB_PASSWORD || true)"
else
  JWT_SECRET="$(openssl rand -base64 48 | tr -d '\n')"
  OLD_DB_URL=""; OLD_DB_USERNAME="qc"; OLD_DB_PASSWORD=""
fi

echo "Database (an existing PostgreSQL; press Enter to keep the value in brackets)."
while true; do
  read -r -p "  JDBC URL [${OLD_DB_URL:-e.g. jdbc:postgresql://10.0.1.25:5432/qc_db}]: " DB_URL
  DB_URL="${DB_URL:-$OLD_DB_URL}"
  case "$DB_URL" in jdbc:postgresql://*) break ;; *) echo "    Must start with jdbc:postgresql://" ;; esac
done
read -r -p "  User [${OLD_DB_USERNAME:-qc}]: " DB_USERNAME
DB_USERNAME="${DB_USERNAME:-${OLD_DB_USERNAME:-qc}}"
while true; do
  read -r -s -p "  Password${OLD_DB_PASSWORD:+ (Enter = keep the current one)}: " DB_PASSWORD; echo
  DB_PASSWORD="${DB_PASSWORD:-$OLD_DB_PASSWORD}"
  [ -n "$DB_PASSWORD" ] && break
  echo "    The database password is required."
done

GENERATED=()
echo "Starter passwords (hidden while typing). Leave empty to generate one."
for account in devadmin admin qc viewer; do
  while true; do
    read -r -s -p "  $account: " first; echo
    if [ -z "$first" ]; then
      printf -v "SEED_$account" '%s' "$(generate 14)"; GENERATED+=("$account"); break
    fi
    if [ "${#first}" -lt 8 ]; then echo "    At least 8 characters, please."; continue; fi
    read -r -s -p "  $account again: " second; echo
    if [ "$first" != "$second" ]; then echo "    The two do not match, try again."; continue; fi
    printf -v "SEED_$account" '%s' "$first"; break
  done
done

# Written to a private temporary file (removed on exit) so no value appears in the process list.
umask 077
ENV_FILE="$(mktemp)"
trap 'rm -f "$ENV_FILE"' EXIT
{
  printf 'DB_URL=%s\n' "$DB_URL"
  printf 'DB_USERNAME=%s\n' "$DB_USERNAME"
  printf 'DB_PASSWORD=%s\n' "$DB_PASSWORD"
  printf 'JWT_SECRET=%s\n' "$JWT_SECRET"
  printf 'SEED_DEV_ADMIN_PASSWORD=%s\n' "$SEED_devadmin"
  printf 'SEED_ADMIN_PASSWORD=%s\n' "$SEED_admin"
  printf 'SEED_QC_PASSWORD=%s\n' "$SEED_qc"
  printf 'SEED_VIEWER_PASSWORD=%s\n' "$SEED_viewer"
} > "$ENV_FILE"

kubectl get namespace "$NAMESPACE" >/dev/null 2>&1 || kubectl create namespace "$NAMESPACE"
kubectl -n "$NAMESPACE" create secret generic "$NAME" --from-env-file="$ENV_FILE" --dry-run=client -o yaml \
  | kubectl apply -f - >/dev/null

echo
echo "Secret $NAME saved in namespace $NAMESPACE (keys: DB_URL DB_USERNAME DB_PASSWORD JWT_SECRET SEED_DEV_ADMIN_PASSWORD SEED_ADMIN_PASSWORD SEED_QC_PASSWORD SEED_VIEWER_PASSWORD)."
if [ "${#GENERATED[@]}" -gt 0 ]; then
  echo
  echo "Generated starter passwords — write them down now, they are not shown again:"
  for account in "${GENERATED[@]}"; do var="SEED_$account"; printf '  %-9s %s\n' "$account" "${!var}"; done
fi
if [ "$MODE" = "--update" ]; then
  echo
  echo "Note: starter passwords are used only when the database is new. For existing accounts, reset the password"
  echo "in the app (Users → Reset password) instead."
  if kubectl -n "$NAMESPACE" get deployment backend >/dev/null 2>&1; then
    kubectl -n "$NAMESPACE" rollout restart deployment/backend >/dev/null && echo "Backend restarted to read the Secret again."
  fi
fi
