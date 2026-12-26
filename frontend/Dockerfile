# ---- build ----------------------------------------------------------------
FROM node:26-alpine AS build
WORKDIR /build

COPY package*.json ./
RUN npm ci

COPY . .
# Baked into the bundle: the public contact address in the footer and privacy policy.
ARG VITE_CONTACT_EMAIL=
ENV VITE_CONTACT_EMAIL=$VITE_CONTACT_EMAIL
RUN npm run build

# ---- serve ----------------------------------------------------------------
FROM nginx:1.27-alpine
COPY --from=build /build/dist /usr/share/nginx/html
COPY nginx/default.conf /etc/nginx/conf.d/default.conf
COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf

EXPOSE 80
