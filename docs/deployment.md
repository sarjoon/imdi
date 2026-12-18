# Deployment and Control-M

The implementation is ready for environment configuration and acceptance testing. Production connectivity is not assumed.

1. Build with an approved JDK 17 using mvn verify. The current workstation blocks the installed JDK 17 through Windows Application Control; the standalone core and file-engine suites run on the approved JDK 11. Do not bypass that policy.
2. Replace all source SELECT and instrument lookup templates with deployment-owned SQL resources. Configure per-feed references and validate product/market eligibility. The alias instrument_code must represent the reference accepted by that feed's file columns, which may differ between static and price outputs.
3. Set IMDI_DB_URL, IMDI_DB_USER and IMDI_DB_PASSWORD through the environment/secret-management mechanism. The datasource serves SELECT lookups and Spring Batch metadata; no business target INSERTs exist. Install the standard metadata schema for the deployed Spring Batch version before enabling jobs. Automatic production schema initialization stays disabled.
4. Configure inbound, outbound and result-folder paths and the external lookup-csv location. The scheduler account needs read access to input/configuration files and create/rename access to output folders. Verify atomic directory rename support on the target filesystem. Consumers must ignore .imdi-* temporary directories.
5. Configure Control-M command jobs using sh /opt/imdi/scripts/run-imdi.sh (or the PowerShell equivalent). Pass explicit --job, --feed and --businessDate. load-response additionally accepts --input. Routing comes from the selected feed, not overriding command arguments. Preserve nonzero exit statuses as failures.
6. Schedule source selection before the corresponding response transformation. Reuse the same identifying parameters for a failed-job restart. A completed Spring Batch instance is not silently rerun. Archive or authorize replacement of existing run directories before any different-data reprocessing.
7. Define retention/archival policy and final filename conventions with operations. Default filenames use family names inside a feed/date directory. No files are sent to SFTP and no destination importer is invoked.
8. Run the shell core/file suites on the target Unix host, followed by Maven/Spring integration checks and real database connectivity checks. Compare each output family with approved expected files using matching raw Bloomberg responses. Review DEFERRED.txt and resolve its listed business decisions before declaring those cases complete.

Example Control-M commands:

```sh
export JAVA_HOME=/opt/jdk-17
sh /opt/imdi/scripts/run-imdi.sh --spring.config.additional-location=file:/opt/imdi/config/application-example.yml --job=generate-soi --feed=bonds-price-us --businessDate=2024-02-02
sh /opt/imdi/scripts/run-imdi.sh --spring.config.additional-location=file:/opt/imdi/config/application-example.yml --job=load-response --feed=bonds-price-us --businessDate=2024-02-02 --input=/data/imdi/inbound/Bonds_Price_US_20240202.out
```
