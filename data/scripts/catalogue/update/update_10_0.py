import shutil
import os
from pathlib import Path
import pandas as pd
from decouple import config

def get_data_model(profile_path, path_to_write, profile):
    # get data model from profile and write to file
    data_model = pd.DataFrame()
    for file_name in os.listdir(profile_path):
        if '.csv' in file_name:
            file_path = Path.joinpath(profile_path, file_name)
            df = pd.read_csv(file_path, keep_default_na=False, dtype='object')
            df['new_profiles'] = df['profiles'].apply(lambda x: x.split(','))
            df = df[df['new_profiles'].apply(lambda x: any(item in profile for item in x))]
            df = df.drop('new_profiles', axis=1, inplace=False)
            data_model = pd.concat([data_model, df])

    data_model.to_csv(path_to_write + '/molgenis.csv', index=None)


class Transform:
    """General functions to update catalogue data model.
    """

    def __init__(self, schema_name):
        self.schema_name = schema_name
        self.path = self.schema_name + '_data/'
        self.profile = self.get_profile()

    def get_profile(self):
        df_profile = pd.read_csv(self.path + 'Profiles.csv', dtype='object')
        profile = df_profile.columns.to_list()

        return profile

    def delete_data_model_file(self):
        """Delete molgenis.csv and molgenis_settings.csv
        """
        os.remove(self.path + 'molgenis.csv')

    def update_data_model_file(self):
        """Get data model from profile and copy molgenis.csv to appropriate folder
        """
        profile_path = Path().cwd().joinpath('..', '..', '..', '_models', 'shared')
        path_to_write = self.path
        get_data_model(profile_path, path_to_write, self.profile)

    def update_settings(self):
        """Get the rights settings form the repository
        """
        if not bool(set(self.profile) & {'DataCatalogueFlat', 'Patient registry'}):
            if 'molgenis_settings.csv' in os.listdir(self.path):
                os.remove(self.path + 'molgenis_settings.csv')

        if bool(set(self.profile) & {'CohortsStaging', 'UMCUCohorts', 'UMCGCohortsStaging', 'INTEGRATE'}):
            settings_path = Path().cwd().joinpath('..', '..', '..', '_settings', 'datacatalogue_cohortstaging',
                                                  'molgenis_settings.csv')
        elif 'RWEStaging' in self.profile:
            settings_path = Path().cwd().joinpath('..', '..', '..', '_settings', 'datacatalogue_rwestaging',
                                                                                 'molgenis_settings.csv')
        elif 'NetworksStaging' in self.profile:
            settings_path = Path().cwd().joinpath('..', '..', '..', '_settings', 'datacatalogue_networkstaging',
                                                  'molgenis_settings.csv')

        if bool(set(self.profile) & {'CohortsStaging', 'UMCUCohorts', 'UMCGCohortsStaging', 'INTEGRATE', 'RWEStaging',
                            'NetworksStaging'}):
            shutil.copy(settings_path, self.path + 'molgenis_settings.csv')

    def transform_data(self):
        """Make changes per table
        """
        # change table name
        if 'Organisations' + '.csv' in os.listdir(self.path):
            os.rename(self.path + 'Organisations.csv', self.path + 'Organisation roles.csv')

        df_organisation_roles = pd.read_csv(self.path + 'Organisation roles.csv', dtype='object', keep_default_na=False)
        df_organisation_roles.rename(columns={'other organisations': 'organisation not in ROR'}, inplace=True)
        df_agents = pd.read_csv(self.path + 'Agents.csv', dtype='object', keep_default_na=False)
        if not len(df_agents) == 0:
            df_organisation_roles = pd.concat([df_agents, df_organisation_roles], ignore_index=True)
            df_organisation_roles.fillna('', inplace=True)
        df_organisation_roles.to_csv(self.path + 'Organisation roles.csv', index=None)
