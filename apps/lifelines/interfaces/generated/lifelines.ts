// Generated (on: 2026-12-28T15:41:00.510367) from Generator.java for schema: ll_demo

export interface IMgTableClass {
  mg_tableclass?: string;
}

export interface IFile {
  id?: string;
  size?: number;
  extension?: string;
  filename?: string;
  url?: string;
}

export interface ITreeNode {
  name: string;
  children?: ITreeNode[];
  parent?: {
    name: string;
  };
}

export interface IOntologyNode extends ITreeNode {
  code?: string;
  definition?: string;
  ontologyTermURI?: string;
  order?: number;
}

export interface IAgeGroup extends IMgTableClass {
  order?: number;
  name: string;
  label?: string;
  tags?: string[];
  parent?: IAgeGroup;
  codesystem?: string;
  code?: string;
  ontologyTermURI?: string;
  definition?: string;
  children?: IAgeGroup[];
}

export interface IAgeGroup_agg {
  count: number;
}

export interface IAssessment extends IMgTableClass {
  id: number;
  name: string;
}

export interface IAssessment_agg {
  count: number;
}

export interface IGender extends IMgTableClass {
  order?: number;
  name: string;
  label?: string;
  tags?: string[];
  parent?: IGender;
  codesystem?: string;
  code?: string;
  ontologyTermURI?: string;
  definition?: string;
  children?: IGender[];
}

export interface IGender_agg {
  count: number;
}

export interface ISection extends IMgTableClass {
  name: string;
}

export interface ISection_agg {
  count: number;
}

export interface ISubsection extends IMgTableClass {
  name: string;
  sections: any;
  wiki?: string;
}

export interface ISubsection_agg {
  count: number;
}

export interface IVariable extends IMgTableClass {
  id: number;
  name: string;
  label?: string;
  definition_en?: string;
  definition_nl?: string;
  subsections?: any;
  variants?: any;
  subvariable_of?: any;
  subvariables?: IVariable[];
  options?: IVariableEnum[];
}

export interface IVariable_agg {
  count: number;
}

export interface IVariableEnum extends IMgTableClass {
  variable: any;
  code: number;
  label_en?: string;
  label_nl?: string;
}

export interface IVariableEnum_agg {
  count: number;
}

export interface IVariant extends IMgTableClass {
  id: number;
  name?: string;
  assessment_id: any;
}

export interface IVariant_agg {
  count: number;
}

export interface IWho extends IMgTableClass {
  ll_nr: number;
  gender_group: IOntologyNode;
  age_group_at_1a?: IOntologyNode;
  age_group_at_2a?: IOntologyNode;
  age_group_at_3a?: IOntologyNode;
  year_of_birth: number;
  subcohortgwas_group: boolean;
  subcohortugli_group: boolean;
  subcohortdeep_group: boolean;
  subcohortdag3_group: boolean;
  variants?: any;
}

export interface IWho_agg {
  count: number;
}
