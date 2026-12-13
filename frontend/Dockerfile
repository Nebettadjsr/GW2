# syntax=docker/dockerfile:1
# Static Vue frontend runtime image (STORY-INFRA-007, ADR-011). Build from the repository root:
#   docker build -t gw2-frontend frontend
# Node only builds; the runtime stage is the maintained unprivileged Nginx image plus dist/ and one
# config template. Tags float with upstream patch releases; pass --build-arg to pin a digest.
ARG NODE_IMAGE=node:22-alpine
ARG NGINX_IMAGE=nginxinc/nginx-unprivileged:stable-alpine

FROM ${NODE_IMAGE} AS build
WORKDIR /src
# Dependencies first so a source-only change reuses the installed node_modules layer.
COPY package.json package-lock.json ./
RUN npm ci
COPY index.html welcome.html tsconfig.json vite.config.ts ./
COPY public/ public/
COPY src/ src/
COPY scripts/prerender-home.mjs scripts/prerenderHome.mjs scripts/
# Optional public operator facts (src/shell/operatorFacts.ts) baked into the static pages. Unset/empty
# means "not configured". Only these public values are accepted; no .env file is copied (see
# Dockerfile.dockerignore) and no legal text is invented here.
ARG VITE_OPERATOR_NAME=
ARG VITE_OPERATOR_ADDRESS=
ARG VITE_OPERATOR_COUNTRY=
ARG VITE_HOSTING_REGION=
ARG VITE_PUBLIC_DOMAIN=
ARG VITE_CONTACT_EMAIL=
# `npm run build` is the existing reproducible type check followed by `vite build`.
RUN npm run build

FROM ${NGINX_IMAGE}
# Rendered to /etc/nginx/conf.d/default.conf at start by the image's envsubst entrypoint, which
# substitutes only variables present in the environment (nginx's own $variables are untouched).
COPY default.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist/ /usr/share/nginx/html/
# Internal backend that /api/ is forwarded to; override at run time (host name on the shared network).
ENV GW2_BACKEND_ORIGIN=http://backend:8080
# Preserve Nginx request/upstream variables when rendering the one configured origin.
ENV NGINX_ENVSUBST_FILTER=^GW2_BACKEND_ORIGIN$
# Unprivileged (uid 101) listener; the pid file and temp paths of this image are already writable.
EXPOSE 8080
