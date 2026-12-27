# NAWODY backend on Render

## Purpose

The first Render service is a lightweight public HTTP API for app metadata and health checks. It is not a VPN endpoint, proxy, tunnel, or traffic relay.

## Deployment

The root `render.yaml` defines one Render Web Service:

- Name: `nawody-api`
- Region: Frankfurt
- Plan: Free
- Runtime: Node.js
- Health check: `/health`

The Blueprint must be reviewed and approved in Render before any service is created. The free instance may spin down after inactivity and is intended for development/testing, not production availability.

## Endpoints

- `GET /health`: service health.
- `GET /api/v1/info`: API version and implemented capabilities.

The API intentionally does not store VPN credentials or profiles. Future account/profile features require authentication, secure storage, access controls, and an explicit data model before implementation.

## Important limitation

Render Web Services receive public HTTP traffic through Render's HTTP load balancer. This service cannot act as the public Xray/VLESS VPN server. NAWODY's actual VPN tunnels must connect to a separately hosted VPN server that supports the required network protocols.
