# Target server requirements:
# empty and updated to latest emx2 version
# 'erdera' schema should be made with PATIENT_REGISTRY template, without demo data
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

RD3_SCHEMA_NAME = config('MG_RD3_SCHEMA_NAME')

print('-----  Config variables loaded ----')

print('SOURCE_SERVER_URL: ' + SOURCE_SERVER_URL)
print('SOURCE_SERVER_TOKEN: *****')

print('TARGET_SERVER_URL: ' + TARGET_SERVER_URL)
print('TARGET_SERVER_TOKEN: *****')

print('RD3_SCHEMA_NAME: ' + str(RD3_SCHEMA_NAME))

print('-------------------')

if not os.path.isdir('./files'):
    os.mkdir('./files')

os.chdir('./files')

# instantiate Client for source server:
source = Client(SOURCE_SERVER_URL, schema=RD3_SCHEMA_NAME, token=SOURCE_SERVER_TOKEN)

# ETL for erdera schema data:
print('Extract data from ' + RD3_SCHEMA_NAME + ': ' + RD3_SCHEMA_NAME + '_data.zip')
asyncio.run(source.export(filename=RD3_SCHEMA_NAME + '_data.zip'))
# transform data from schema
print('Transform data from ' + RD3_SCHEMA_NAME)
# unzip schema data
zip_handling = Zip(RD3_SCHEMA_NAME)
zip_handling.unzip_data()
# transform schema data:
update = Transform(schema_name=RD3_SCHEMA_NAME)
# update data model file
update.delete_data_model_file()
# update.update_data_model_file()
update.transform_data()
zip_handling.zip_data()

# download ID bank schema
print('Extract data from Staging area ids')
asyncio.run(source.export(schema='Staging area ids', filename='Staging area ids.zip'))

# instantiate Client for target server:
target = Client(TARGET_SERVER_URL, schema=RD3_SCHEMA_NAME, token=TARGET_SERVER_TOKEN)
# upload erdera data to target server
asyncio.run(target.upload_file(file_path=RD3_SCHEMA_NAME + '_upload.zip', schema=RD3_SCHEMA_NAME))
# upload ID bank schema
asyncio.run(target.upload_file(file_path='Staging area ids.zip', schema='Staging area ids'))

# ETL for other schemas:
for schema in source.get_schemas():
    schema_name = schema.get('name')
    schema_description = schema.get('description')
    # TODO: in list below include schema names that do not need migration on rd3 servers (e.g. ontology mapping)
    if schema_name not in ['CatalogueOntologies', RD3_SCHEMA_NAME, 'Staging area ids', '_SYSTEM_', 'pet store',
                           'Aggregates', 'cms'] and schema_name not in target.schema_names:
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
        # update.update_data_model_file()
        update.transform_data()
        zip_handling.zip_data()

        # # instantiate Client for target server:
        target = Client(TARGET_SERVER_URL, RD3_SCHEMA_NAME, token=TARGET_SERVER_TOKEN)
        # create new schema
        if schema_name not in target.schema_names:
            asyncio.run(target.create_schema(name=schema_name, description=schema_description,
                                             template='PATIENT_REGISTRY_STAGING'))
        # upload zipped data to target server:
        asyncio.run(target.upload_file(file_path=schema_name + '_upload.zip', schema=schema_name))
