Grafana reads alerting provisioning files from this folder. Alert rules of this project are
Prometheus rules (`infra/observability/prometheus/alerts.yml`), not Grafana alerts, so it is empty
on purpose; the folder exists so Grafana does not log an error for a missing directory.
