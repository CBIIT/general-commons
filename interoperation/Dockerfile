FROM node:26.13.1-trixie-slim AS build
WORKDIR /usr/src/app
COPY package.json package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force

FROM node:26.13.1-trixie-slim AS fnl_base_image
WORKDIR /usr/src/app
RUN apt-get update && \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --only-upgrade \
        libc-bin=2.41-12+deb13u6 \
        libc6=2.41-12+deb13u6 \
        libssl3t64=3.5.10-1~deb13u1 \
        openssl-provider-legacy=3.5.10-1~deb13u1 && \
    rm -rf /var/lib/apt/lists/*
RUN rm -rf \
        /usr/local/lib/node_modules/npm \
        /usr/local/bin/npm \
        /usr/local/bin/npx \
        /usr/local/lib/node_modules/corepack \
        /usr/local/bin/corepack \
        /opt/yarn* \
        /usr/local/bin/yarn \
        /usr/local/bin/yarnpkg
COPY --from=build --chown=node:node /usr/src/app/node_modules ./node_modules
COPY --chown=node:node package.json app.js config.js logger.js ./
COPY --chown=node:node bin ./bin
COPY --chown=node:node graphql ./graphql
COPY --chown=node:node data-management ./data-management
COPY --chown=node:node routes ./routes
COPY --chown=node:node services ./services
COPY --chown=node:node constants ./constants
USER node
ENV PORT=4030
ENV NODE_ENV=production
EXPOSE 4030
CMD [ "node", "./bin/www.js" ]
