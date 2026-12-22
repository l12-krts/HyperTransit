# MOTIS with Attica's streets and timetables already imported (see prepare.sh).
# Keep in step with prepare.sh.
ARG MOTIS_IMAGE=ghcr.io/motis-project/motis:master
FROM ${MOTIS_IMAGE}
WORKDIR /work
COPY data /work/data
EXPOSE 8080
CMD ["/motis", "server", "/work/data"]
