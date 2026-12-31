# BusyBox 1.37.0-musl, linux/amd64 platform manifest
FROM busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a
COPY www/ /fixture/
USER 65534:65534
EXPOSE 8080
HEALTHCHECK --interval=2s --timeout=2s --retries=3 CMD wget -Y off -qO- http://127.0.0.1:8080/ | cmp - /fixture/index.html
CMD ["sh", "-ec", "cat /fixture/index.html; exec httpd -f -p 8080 -h /fixture"]
