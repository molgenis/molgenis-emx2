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
    label?: string;
    code?: string;
    definition?: string;
    ontologyTermURI?: string;
    order?: number;
}

export interface ICategory extends IMgTableClass {
    name: string;
}

export interface ICategory_agg {
    count: number
}

export interface IOrder extends IMgTableClass {
    orderId: string;
    pet?: any;
    quantity?: string;
    price?: number;
    complete?: boolean;
    status?: string;
    timestamp?: string;
}

export interface IOrder_agg {
    count: number
}

export interface IPet extends IMgTableClass {
    name: string;
    category: any;
    photoUrls?: string[];
    status?: string;
    tags?: IOntologyNode[];
    weight: number;
    orders?: IOrder[];
}

export interface IPet_agg {
    count: number
}

export interface ITag extends IMgTableClass {
    order?: number;
    name: string;
    label?: string;
    tags?: string[];
    parent?: ITag;
    codesystem?: string;
    code?: string;
    ontologyTermURI?: string;
    definition?: string;
    children?: ITag[];
}

export interface ITag_agg {
    count: number
}

export interface IUser extends IMgTableClass {
    username: string;
    firstName?: string;
    lastName?: string;
    picture?: IFile;
    email?: string;
    password?: string;
    phone?: string;
    userStatus?: number;
    pets?: any;
    street?: string;
}

export interface IUser_agg {
    count: number
}


