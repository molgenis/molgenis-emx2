# Target server requirements:
# empty and updated to latest emx2 version
# 'catalogue' schema (or for UMCG 'UMCG' schema) should be made with DATA_CATALOGUE template, without demo data
from decouple import config
from molgenis_emx2_pyclient import Client
from catalogue_util.zip_handling import Zip
from update.update_10_0 import Transform
import os
import asyncio


# Data model details
DATA_MODEL_VERSION = config('MG_DATA_MODEL_VERSION')

# Source server details
SOURCE_SERVER_URL = config('MG_SOURCE_SERVER_URL')
SOURCE_SERVER_TOKEN = config('MG_SOURCE_SERVER_TOKEN')

# Target server details
TARGET_SERVER_URL = config('MG_TARGET_SERVER_URL')
TARGET_SERVER_TOKEN = config('MG_TARGET_SERVER_TOKEN')

SOURCE_CATALOGUE_SCHEMA_NAME = config('MG_SOURCE_CATALOGUE_SCHEMA_NAME')
TARGET_CATALOGUE_SCHEMA_NAME = config('MG_TARGET_CATALOGUE_SCHEMA_NAME')

print('-----  Config variables loaded ----')

print('SOURCE_SERVER_URL: ' + SOURCE_SERVER_URL)
print('SOURCE_SERVER_TOKEN: *****')

print('TARGET_SERVER_URL: ' + TARGET_SERVER_URL)
print('TARGET_SERVER_TOKEN: *****')

print('SOURCE_CATALOGUE_SCHEMA_NAME: ' + str(SOURCE_CATALOGUE_SCHEMA_NAME))
print('TARGET_CATALOGUE_SCHEMA_NAME: ' + str(TARGET_CATALOGUE_SCHEMA_NAME))

print('-------------------')

if not os.path.isdir('./files'):
    os.mkdir('./files')

os.chdir('./files')

# instantiate Client for source server:
source = Client(SOURCE_SERVER_URL, schema=SOURCE_CATALOGUE_SCHEMA_NAME, token=SOURCE_SERVER_TOKEN)
#
# # ETL for catalogue schema data:
# print('Extract data from ' + SOURCE_CATALOGUE_SCHEMA_NAME + ': ' + SOURCE_CATALOGUE_SCHEMA_NAME + '_data.zip')
# asyncio.run(source.export(filename=SOURCE_CATALOGUE_SCHEMA_NAME + '_data.zip'))
# # transform data from schema
# print('Transform data from ' + SOURCE_CATALOGUE_SCHEMA_NAME)
# # unzip schema data
# zip_handling = Zip(SOURCE_CATALOGUE_SCHEMA_NAME)
# zip_handling.unzip_data()
# # transform schema data:
# update = Transform(schema_name=SOURCE_CATALOGUE_SCHEMA_NAME)
# # update data model file
# update.delete_data_model_file()
# update.update_data_model_file()
# update.get_settings()
# update.transform_data()
# zip_handling.zip_data()
#
# instantiate Client for target server:
target = Client(TARGET_SERVER_URL, schema=TARGET_CATALOGUE_SCHEMA_NAME, token=TARGET_SERVER_TOKEN)
# # upload catalogue data to target server
# asyncio.run(target.upload_file(file_path=SOURCE_CATALOGUE_SCHEMA_NAME + '_upload.zip', schema=TARGET_CATALOGUE_SCHEMA_NAME))

# ETL for other schemas:
for schema in source.get_schemas():
    schema_name = schema.get('name')
    schema_description = schema.get('description')
    if schema_name not in ['CatalogueOntologies', SOURCE_CATALOGUE_SCHEMA_NAME, '_SYSTEM_', 'pet store', 'Aggregates', 'cms'] and schema_name not in target.schema_names:
        # instantiate Client for source schema:
        source = Client(SOURCE_SERVER_URL, schema=schema_name, token=SOURCE_SERVER_TOKEN)

        # extract data
        print('Extract data from ' + schema_name + ': ' + schema_name + '_data.zip')
        asyncio.run(source.export(filename=schema_name + '_data.zip'))

        # transform data from schema
        print('Transform data from ' + schema_name)
        # unzip schema data
        zip_handling = Zip(schema_name)
        zip_handling.unzip_data()

        # transform schema data:
        update = Transform(schema_name=schema_name)
        # update data model file
        update.delete_data_model_file()
        update.update_data_model_file()
        update.update_settings()
        update.transform_data()
        zip_handling.zip_data()

        # # instantiate Client for target server:
        target = Client(TARGET_SERVER_URL, TARGET_CATALOGUE_SCHEMA_NAME, token=TARGET_SERVER_TOKEN)
        # create new schema
        if schema_name not in target.schema_names:
            asyncio.run(target.create_schema(name=schema_name, description=schema_description))
        # upload zipped data to target server:
        asyncio.run(target.upload_file(file_path=schema_name + '_upload.zip', schema=schema_name))
